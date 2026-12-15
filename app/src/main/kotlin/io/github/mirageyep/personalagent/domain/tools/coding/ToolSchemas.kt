package io.github.mirageyep.personalagent.domain.tools.coding

import io.github.mirageyep.personalagent.domain.llm.ToolSpec
import io.github.mirageyep.personalagent.domain.model.CodingTools
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * What models are offered (PLAN §9.2.3). Fixed texts: the project path is in the system prompt, so these never change
 * per thread. Schemas use only type, description, properties and required, which every supported API accepts; limits
 * are in the descriptions and enforced in [CodingToolExecutor].
 */
object ToolSchemas {
    private class Param(val name: String, val type: String, val description: String)

    private fun string(name: String, description: String) = Param(name, "string", description)

    private fun integer(name: String, description: String) = Param(name, "integer", description)

    private fun boolean(name: String, description: String) = Param(name, "boolean", description)

    private fun schema(vararg params: Param, required: List<String> = emptyList()): String = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            for (p in params) {
                putJsonObject(p.name) {
                    put("type", p.type)
                    put("description", p.description)
                }
            }
        }
        if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    }.toString()

    val LIST_DIR =
        ToolSpec(
            CodingTools.LIST_DIR,
            "List the files and folders in a project folder. Folders end with \"/\" and files show their size. " +
                "Contents of .git, node_modules, build, .gradle, __pycache__ and .venv are not listed. At most 500 " +
                "entries.",
            schema(
                string("path", "Folder to list, relative to the project folder. Default \".\"."),
                integer("depth", "Levels to show, 1 to 4. Default 1."),
                string("glob", "Only list files whose name matches this pattern, for example \"*.py\".")
            )
        )

    val READ_FILE =
        ToolSpec(
            CodingTools.READ_FILE,
            "Read a text file from the project. Each line starts with its line number and a tab; that prefix is not " +
                "part of the file. Returns at most 2000 lines or 40 KB per call; use offset to read further. Binary " +
                "files are not shown.",
            schema(
                string("path", "File to read, relative to the project folder."),
                integer("offset", "First line to read, counting from 1. Default 1."),
                integer("limit", "Number of lines to read, at most 2000. Default 2000."),
                required = listOf("path")
            )
        )

    val SEARCH_TEXT =
        ToolSpec(
            CodingTools.SEARCH_TEXT,
            "Search the contents of files in the project, like grep -rn. Returns matching lines as path:line: text, " +
                "at most 100. Binary files and the folders that list_dir skips are not searched.",
            schema(
                string("pattern", "Text to find. Plain text unless regex is true."),
                string("path", "Folder or file to search, relative to the project folder. Default \".\"."),
                string("glob", "Only search files whose name matches this pattern, for example \"*.kt\"."),
                boolean("regex", "Treat pattern as an extended regular expression (grep -E). Default false."),
                boolean("ignore_case", "Match regardless of case. Default false."),
                required = listOf("pattern")
            )
        )

    val EDIT_FILE =
        ToolSpec(
            CodingTools.EDIT_FILE,
            "Replace text in an existing text file. old_text must match exactly once, including whitespace and " +
                "indentation; add surrounding lines to make it unique, or set replace_all. Files up to 128 KB. The " +
                "user may have to approve the change.",
            schema(
                string("path", "File to change, relative to the project folder."),
                string(
                    "old_text",
                    "The exact text to replace, including whitespace and indentation, without line-number prefixes."
                ),
                string("new_text", "The text to put in its place."),
                boolean("replace_all", "Replace every occurrence instead of exactly one. Default false."),
                required = listOf("path", "old_text", "new_text")
            )
        )

    val WRITE_FILE =
        ToolSpec(
            CodingTools.WRITE_FILE,
            "Create a file, or replace the whole content of an existing one. Prefer edit_file for changes to " +
                "existing files. Files up to 128 KB. The user may have to approve the change.",
            schema(
                string(
                    "path",
                    "File to create or replace, relative to the project folder. Missing folders are created."
                ),
                string("content", "The complete content of the file."),
                required = listOf("path", "content")
            )
        )

    val RUN_SHELL =
        ToolSpec(
            CodingTools.RUN_SHELL,
            "Run a bash command in Termux, a Linux environment on the user's phone, starting in the project folder. " +
                "Stdin is empty, so use non-interactive options (for example pkg install -y). Long output is " +
                "shortened to its beginning and end. The command is stopped after timeout_seconds. The user may have " +
                "to approve it.",
            schema(
                string("command", "A bash command line."),
                string("workdir", "Folder to run in, relative to the project folder. Default \".\"."),
                integer("timeout_seconds", "Stop the command after this many seconds, 1 to 600. Default 60."),
                required = listOf("command")
            )
        )

    /** In [CodingTools.names] order. */
    val all: List<ToolSpec> = listOf(LIST_DIR, READ_FILE, SEARCH_TEXT, EDIT_FILE, WRITE_FILE, RUN_SHELL)
}
