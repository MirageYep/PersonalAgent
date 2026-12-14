#!/usr/bin/env python3
"""Dev-only fake LLM server: OpenAI-compatible /v1/models and streaming /v1/chat/completions.

    python3 tools/fake-llm-server/server.py --port 8787

From the Android emulator use the base URL http://10.0.2.2:8787/v1 (no key needed). It listens on 127.0.0.1 only and
logs no message content. The last user message picks the behavior:

    slow      stream for about a minute (try Stop, or kill the app)
    think     send reasoning before the answer
    error N   fail with HTTP status N (401, 429, 500, 529, ...)
    drop      close the connection in the middle of the reply
    empty     reply with no text
    prompt    reply with the system prompt and the last message, as received

Memory: "I like X", "I live in X" / "I moved to X" and "forget X" are learned when the app asks for memory operations.
"""

import argparse
import json
import re
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MODELS = ["fake-fast", "fake-thinker"]

MARKDOWN = """## A quick plan

Here is a **streamed** reply with a bit of everything:

1. Warm up for *ten* minutes
2. Run `4 x 100 m` strides
3. Cool down

| Day | Distance |
|-----|----------|
| Wed | 6 km     |
| Sun | 14 km    |

> Slow is fine on the long run.

```kotlin
// Minutes per kilometre
fun pace(minutes: Double, km: Double) = minutes / km
```

More at [example.com](https://example.com).
"""

SLOW = " ".join(f"This is sentence number {i} of a deliberately slow reply." for i in range(1, 121))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        if self.path.rstrip("/") == "/v1/models":
            self.send_json(200, {"object": "list", "data": [{"id": m, "object": "model"} for m in MODELS]})
        else:
            self.send_json(404, {"error": {"message": "not found"}})

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        if self.path.rstrip("/") != "/v1/chat/completions":
            return self.send_json(404, {"error": {"message": "not found"}})
        messages = body.get("messages", [])
        system = next((text_of(m) for m in messages if m.get("role") in ("system", "developer")), "")
        last_user = next((text_of(m) for m in reversed(messages) if m.get("role") == "user"), "")
        # The app puts the send time and memories first; only the user's own words choose the behavior.
        prompt = re.split("</sent_at>|</memories>", last_user)[-1].strip().lower()

        failure = re.match(r"error (\d{3})", prompt)
        if failure:
            code = int(failure.group(1))
            return self.send_json(code, {"error": {"message": f"Simulated HTTP {code}", "code": "simulated"}})

        reasoning = ""
        if "title for this conversation" in system:
            reply, delay = "Fake server chat", 0.01
        elif system.startswith("You maintain long-term memory"):
            reply, delay = memory_operations(last_user), 0.01
        elif prompt.startswith("prompt"):
            reply, delay = f"```\n{system}\n---\n{last_user}\n```", 0.01
        elif prompt.startswith("slow"):
            reply, delay = SLOW, 0.05
        elif prompt.startswith("empty"):
            reply, delay = "", 0.01
        else:
            reply, delay = MARKDOWN, 0.02
        if prompt.startswith("think"):
            reasoning = "The user wants a plan. Keep it short, with **one** table and one code sample. " * 4

        usage = {"prompt_tokens": sum(len(text_of(m)) for m in messages) // 4, "completion_tokens": len(reply) // 4}
        try:
            self.stream(body.get("model", MODELS[0]), reasoning, reply, delay, usage, prompt.startswith("drop"))
        except (BrokenPipeError, ConnectionResetError):
            print("client closed the stream", flush=True)
            self.close_connection = True

    def stream(self, model, reasoning, reply, delay, usage, drop):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True

        def send(delta, finish=None, **extra):
            choice = {"index": 0, "delta": delta, "finish_reason": finish}
            event = {"id": "fake", "object": "chat.completion.chunk", "model": model, "choices": [choice], **extra}
            self.wfile.write(f"data: {json.dumps(event)}\n\n".encode())
            self.wfile.flush()

        send({"role": "assistant", "content": ""})
        for piece in chunks(reasoning):
            send({"reasoning_content": piece})
            time.sleep(delay)
        pieces = chunks(reply)
        for i, piece in enumerate(pieces):
            if drop and i > len(pieces) // 2:
                return
            send({"content": piece})
            time.sleep(delay)
        send({}, finish="stop", usage=usage)
        self.wfile.write(b"data: [DONE]\n\n")

    def send_json(self, status, payload):
        data = json.dumps(payload).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def memory_operations(request):
    """A tiny stand-in for the model: a few fixed sentence patterns."""
    data = json.loads(request)
    operations = []

    def known(word):
        return next((m["id"] for m in data["existing"] if word.lower() in m["content"].lower()), None)

    for message in data["new_messages"]:
        if message["role"] != "user":
            continue
        for verb, rest in re.findall(r"\b(I like|I live in|I moved to|forget) ([^.!?\n]+)", message["text"]):
            evidence = {"evidence": message["id"]}
            if verb == "forget":
                if known(rest):
                    operations.append({"op": "DELETE", "id": known(rest)})
            elif verb == "I like":
                operations.append(
                    {"op": "ADD", "type": "PREFERENCE", "content": f"User likes {rest}", "importance": 3, **evidence}
                )
            elif known("lives in"):
                operations.append({"op": "UPDATE", "id": known("lives in"), "content": f"User lives in {rest}", **evidence})
            else:
                operations.append(
                    {"op": "ADD", "type": "FACT", "content": f"User lives in {rest}", "importance": 4, **evidence}
                )
    return json.dumps({"operations": operations})


def text_of(message):
    content = message.get("content") or ""
    if isinstance(content, list):
        return "\n".join(part.get("text", "") for part in content)
    return content


def chunks(text):
    """Word-sized pieces that keep all whitespace."""
    return re.findall(r"\s*\S+|\s+", text)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--port", type=int, default=8787)
    args = parser.parse_args()
    print(f"Fake LLM server on http://127.0.0.1:{args.port}/v1", flush=True)
    ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()
