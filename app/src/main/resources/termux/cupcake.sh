# Cupcake's helper for Termux (PLAN §9.2.2). Run as: bash -c "<this script>" cupcake <op> <args...>
# It is sent with every command and never installed. Arguments arrive as argv, file contents as base64 on stdin, and
# output is a header line followed by base64 lines, so no text is ever quoted or parsed by a shell on the way.
# File ops are confined to the workspace root: every path is resolved with realpath (which follows symlinks) and must
# lie inside the root. "run" starts in the workspace but is not confined; the user approves each command.

hdr() { printf 'CUPCAKE1 %s\n' "$*"; }
b64() { base64 -w0; printf '\n'; }
fail() {
    hdr "status=error code=$1"
    printf '%s' "${2:-}" | b64
    exit 0
}

expand() {
    case "$1" in
    "~") printf '%s' "$HOME" ;;
    "~/"*) printf '%s/%s' "$HOME" "${1#\~/}" ;;
    *) printf '%s' "$1" ;;
    esac
}

inside() {
    case "$1/" in
    "$ROOT/"*) return 0 ;;
    *) return 1 ;;
    esac
}

# setup <root> <project>: sets ROOT (real path, created) and BASE (the project folder inside it).
setup() {
    local r home
    r=$(expand "${1:-}")
    [ -n "$r" ] || fail bad_root "The workspace folder is empty."
    case "$r" in /*) ;; *) fail bad_root "The workspace folder must start with ~/ or /." ;; esac
    ROOT=$(realpath -m -- "$r") || fail bad_root "$1"
    home=$(realpath -m -- "$HOME")
    if [ "$ROOT" = "/" ] || [ "$ROOT" = "$home" ]; then fail bad_root "The workspace cannot be / or the home folder."; fi
    mkdir -p -- "$ROOT" 2>/dev/null || fail bad_root "Cannot create $1."
    ROOT=$(realpath -- "$ROOT") || fail bad_root "$1"
    BASE=$ROOT
    if [ -n "${2:-}" ]; then
        BASE=$(realpath -m -- "$ROOT/$2") || fail outside_workspace "$2"
        inside "$BASE" || fail outside_workspace "$2"
        mkdir -p -- "$BASE" 2>/dev/null || fail bad_root "Cannot create $2."
    fi
}

# resolve <path>: sets T to the real path, which must be inside ROOT.
resolve() {
    local p
    p=$(expand "${1:-.}")
    [ -n "$p" ] || p=.
    case "$p" in /*) ;; *) p="$BASE/$p" ;; esac
    T=$(realpath -m -- "$p") || fail bad_args "$1"
    inside "$T" || fail outside_workspace "$1"
}

sha() { sha256sum -- "$1" | cut -d' ' -f1; }

regular() {
    [ -e "$T" ] || fail not_found "$1"
    [ -d "$T" ] && fail is_directory "$1"
    [ -f "$T" ] || fail not_regular "$1"
}

PRUNE='.git node_modules build .gradle __pycache__ .venv'

op_probe() {
    local h p g n
    h=0
    command -v python3 >/dev/null 2>&1 && p=1 || p=0
    command -v git >/dev/null 2>&1 && g=1 || g=0
    command -v node >/dev/null 2>&1 && n=1 || n=0
    hdr "status=ok bash=${BASH_VERSION%%(*} python=$p git=$g node=$n"
}

# list <root> <project> <path> <depth> <glob>
op_list() {
    setup "$1" "$2"
    resolve "${3:-.}"
    [ -e "$T" ] || fail not_found "$3"
    [ -d "$T" ] || fail not_directory "$3"
    local depth=${4:-1} glob=${5:-} prune=() d out count
    case "$depth" in [1-4]) ;; *) depth=1 ;; esac
    for d in $PRUNE; do prune+=(-o -name "$d"); done
    if [ -n "$glob" ]; then
        out=$(cd -- "$T" && find . -mindepth 1 -maxdepth "$depth" \( -type d \( -false "${prune[@]}" \) -prune \) \
            -o \( -type f -name "$glob" -printf '%P\t%y\t%s\n' \) 2>/dev/null | sort | head -n 501)
    else
        out=$(cd -- "$T" && find . -mindepth 1 -maxdepth "$depth" \
            \( -type d \( -false "${prune[@]}" \) -printf '%P\t%y\t%s\n' -prune \) -o -printf '%P\t%y\t%s\n' \
            2>/dev/null | sort | head -n 501)
    fi
    count=0
    [ -n "$out" ] && count=$(printf '%s\n' "$out" | wc -l)
    hdr "status=ok count=$count"
    printf '%s' "$out" | head -n 500 | head -c 16384 | b64
}

# read <root> <project> <path> <firstLine> <count> <maxBytes>
op_read() {
    setup "$1" "$2"
    resolve "$3"
    regular "$3"
    local size lines
    size=$(stat -c %s -- "$T")
    if [ "$size" -gt 0 ] && ! grep -qI '' -- "$T"; then
        hdr "status=binary size=$size"
        exit 0
    fi
    lines=$(wc -l <"$T")
    [ -n "$(tail -c1 -- "$T")" ] && lines=$((lines + 1))
    hdr "status=ok size=$size sha256=$(sha "$T") lines=$lines"
    tail -n "+${4:-1}" -- "$T" | head -n "${5:-2000}" | head -c "${6:-40960}" | b64
}

# chunk <root> <project> <path> <offset> <length>: raw bytes, for edits and diffs.
op_chunk() {
    setup "$1" "$2"
    resolve "$3"
    regular "$3"
    hdr "status=ok size=$(stat -c %s -- "$T") sha256=$(sha "$T")"
    tail -c "+$((${4:-0} + 1))" -- "$T" | head -c "${5:-65536}" | b64
}

# write <root> <project> <path> <expected sha256 | absent>; stdin: base64 content.
op_write() {
    setup "$1" "$2"
    resolve "$3"
    [ -d "$T" ] && fail is_directory "$3"
    [ -e "$T" ] && { [ -f "$T" ] || fail not_regular "$3"; }
    local dir now
    dir=$(dirname -- "$T")
    mkdir -p -- "$dir" 2>/dev/null || fail internal "Cannot create the folder."
    TMP=$(mktemp -- "$dir/.cupcake.XXXXXX") || fail internal "Cannot write in the folder."
    trap 'rm -f -- "$TMP"' EXIT
    base64 -d >"$TMP" 2>/dev/null || fail bad_args "The content could not be decoded."
    if [ -e "$T" ]; then
        chmod --reference="$T" -- "$TMP" 2>/dev/null
        now=$(sha "$T")
    else
        chmod 644 -- "$TMP"
        now=absent
    fi
    [ "$now" = "${4:-}" ] || fail changed "$3"
    mv -f -- "$TMP" "$T" || fail internal "Cannot replace the file."
    trap - EXIT
    hdr "status=ok size=$(stat -c %s -- "$T") sha256=$(sha "$T")"
}

# search <root> <project> <path> <pattern> <regex 0|1> <ignoreCase 0|1> <glob> <max>
op_search() {
    setup "$1" "$2"
    resolve "${3:-.}"
    [ -e "$T" ] || fail not_found "$3"
    local args=(-rnIH --color=never) d rel out max=${8:-100} count code
    if [ "${5:-0}" = 1 ]; then args+=(-E); else args+=(-F); fi
    [ "${6:-0}" = 1 ] && args+=(-i)
    [ -n "${7:-}" ] && args+=("--include=$7")
    for d in $PRUNE; do args+=("--exclude-dir=$d"); done
    rel=$(realpath --relative-to="$BASE" -- "$T")
    out=$(cd -- "$BASE" && grep "${args[@]}" -e "$4" -- "$rel" 2>/dev/null | cut -c1-300 | head -n "$((max + 1))")
    code=${PIPESTATUS[0]}
    count=0
    [ -n "$out" ] && count=$(printf '%s\n' "$out" | wc -l)
    hdr "status=ok count=$count"
    printf '%s' "$out" | head -n "$max" | b64
}

tmpdir() { printf '%s/cupcake' "${TMPDIR:-${PREFIX:-}/tmp}"; }

valid_id() { case "${1:-}" in '' | *[!A-Za-z0-9-]*) fail bad_args "Bad request id." ;; esac; }

# cap <file> <head bytes> <tail bytes>: the start and end of long output.
cap() {
    local n
    n=$(stat -c %s -- "$1")
    if [ "$n" -le $(($2 + $3)) ]; then
        b64 <"$1"
    else
        { head -c "$2" -- "$1"; printf '\n[… %d bytes omitted …]\n' $((n - $2 - $3)); tail -c "$3" -- "$1"; } | b64
    fi
}

# run <root> <project> <workdir> <timeoutSec> <requestId> <command>
op_run() {
    setup "$1" "$2"
    resolve "${3:-.}"
    [ -d "$T" ] || fail not_found "$3"
    valid_id "$5"
    local t=${4:-60} dir out err started code ms timed=0
    case "$t" in '' | *[!0-9]*) t=60 ;; esac
    dir=$(tmpdir)
    mkdir -p -- "$dir" || fail internal "Cannot create $dir."
    out="$dir/$5.out"
    err="$dir/$5.err"
    PIDF="$dir/$5.pid"
    trap 'rm -f -- "$out" "$err" "$PIDF"' EXIT
    started=$(date +%s%3N)
    # GNU timeout leads its own process group, so "kill" can end the whole command tree.
    (cd -- "$T" && exec timeout -k 5 "$t" bash -lc "$6") </dev/null >"$out" 2>"$err" &
    printf '%s' "$!" >"$PIDF"
    wait "$!"
    code=$?
    ms=$(($(date +%s%3N) - started))
    if [ "$code" = 124 ] || { [ "$code" = 137 ] && [ "$ms" -ge $((t * 1000)) ]; }; then timed=1; fi
    hdr "status=ok exit=$code timed_out=$timed ms=$ms out_bytes=$(stat -c %s -- "$out") err_bytes=$(stat -c %s -- "$err")"
    cap "$out" 3072 9216
    cap "$err" 1024 3072
}

# kill <requestId>
op_kill() {
    valid_id "$1"
    local f pid i
    f="$(tmpdir)/$1.pid"
    if [ ! -f "$f" ]; then
        hdr "status=ok killed=0"
        exit 0
    fi
    pid=$(cat -- "$f")
    case "$pid" in '' | *[!0-9]*) fail internal "Bad process id." ;; esac
    kill -TERM -- "-$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null
    for i in $(seq 1 20); do
        kill -0 -- "-$pid" 2>/dev/null || break
        sleep 0.1
    done
    kill -KILL -- "-$pid" 2>/dev/null
    hdr "status=ok killed=1"
}

op=${1:-}
shift
case "$op" in
run) ;;
*) export LC_ALL=C ;;
esac
case "$op" in
probe) op_probe ;;
list) op_list "$@" ;;
read) op_read "$@" ;;
chunk) op_chunk "$@" ;;
write) op_write "$@" ;;
search) op_search "$@" ;;
run) op_run "$@" ;;
kill) op_kill "$@" ;;
*) fail bad_args "Unknown operation." ;;
esac
