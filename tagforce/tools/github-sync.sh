#!/usr/bin/env bash
# Keeps the public GitHub repository (a clone of github.com/shen61x/PPSSPP-Duo-TagForce) in step with
# the local development repository: its released patches are the source of truth, the public
# repository is generated from them. Nothing is pushed, no history is rewritten.
#
#   tools/github-sync.sh source REPO VERSION [PATCH_DIR] [BODY_FILE]
#       One commit "TagForce-Duo VERSION" whose source tree is exactly duo-v0.13.0 + both patches of
#       PATCH_DIR (default patches/, checked against SHA256SUMS.txt); the publication files already
#       in the repository stay. No commit when the source is unchanged.
#   tools/github-sync.sh files REPO [MESSAGE_FILE]
#       Copies publish/github to .github, publish/tagforce plus docs, cocoon, tools and tests to
#       tagforce/, gives the copies neutral wording (publish/sanitize.py), updates the marked
#       .gitignore block, checks everything and commits if changed (MESSAGE_FILE: own commit text;
#       README screenshots come from publish/tagforce/screenshots, made by publish/prepare-screenshots.py).
#   tools/github-sync.sh check REPO [PATCH_DIR]
#       Publication check of HEAD (private data, game data, keys, binaries, commit metadata) and,
#       with PATCH_DIR, that the source outside the publication files equals base + patches.
#   tools/github-sync.sh tag REPO VERSION --device-approved
#       Annotated tag tagforce-vVERSION on the source commit of VERSION, only after the device test.
#
# TAGFORCE_GIT_AUTHOR="Name <mail>" sets author and committer (default: the GitHub noreply address).
set -euo pipefail

project=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
base=341cf6d64500a5df196d8c36a9f7b8f29e4f7798
publish="$project/publish"
author=${TAGFORCE_GIT_AUTHOR:-"shen61x <shen61x@users.noreply.github.com>"}
private_words="$project/.local/publish-private-words.txt"

die() { printf '%s\n' "$*" >&2; exit 2; }
usage() { sed -n '6,20p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//' >&2; exit 2; }

[[ $author =~ ^(.+)\ \<([^>]+)\>$ ]] || die "TAGFORCE_GIT_AUTHOR muss \"Name <Mail>\" sein."
export GIT_AUTHOR_NAME=${BASH_REMATCH[1]} GIT_AUTHOR_EMAIL=${BASH_REMATCH[2]}
export GIT_COMMITTER_NAME=${BASH_REMATCH[1]} GIT_COMMITTER_EMAIL=${BASH_REMATCH[2]}
trailer=$'\n\nCo-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>\nClaude-Session: https://claude.ai/code/session_01RQBePDqjqS9Ws9wfSDegcy'

command=${1:-}
repo=${2:-}
[[ -n $command && -n $repo ]] || usage
repo=$(cd -- "$repo" && pwd -P)
git() { command git -C "$repo" "$@"; }

check_repo() {
    git rev-parse --verify -q HEAD >/dev/null || die "Kein Commit in $repo."
    git merge-base --is-ancestor "$base" HEAD || die "HEAD enthält duo-v0.13.0 ($base) nicht."
    [[ $(git symbolic-ref --short HEAD 2>/dev/null) == main ]] || die "Bitte auf Branch main arbeiten."
    [[ -z $(git status --porcelain) ]] || die "Arbeitsbaum von $repo ist nicht sauber."
}

check_patches() {
    local dir=$1
    [[ -f $dir/SHA256SUMS.txt ]] || die "Prüfsummen fehlen: $dir/SHA256SUMS.txt"
    (cd -- "$dir" && sha256sum --quiet --strict -c SHA256SUMS.txt) || die "Patch-Prüfsummen stimmen nicht: $dir"
}

# Tree of duo-v0.13.0 with both patches applied (a separate index; the repository index stays).
source_tree() {
    local dir=$1 index tree
    index=$(mktemp "$repo/.git/tagforce-index.XXXXXX")
    rm -f -- "$index"
    GIT_INDEX_FILE=$index git read-tree "$base"
    GIT_INDEX_FILE=$index git apply --cached "$dir/ppsspp-duo-tagforce3.patch"
    GIT_INDEX_FILE=$index git apply --cached "$dir/ppsspp-duo-test-apk.patch"
    tree=$(GIT_INDEX_FILE=$index git write-tree)
    rm -f -- "$index"
    printf '%s' "$tree"
}

# The .gitignore of a tree with the TagForce-Duo block (publish/gitignore.txt) at its end.
gitignore_blob() {
    local tree=$1
    { git cat-file blob "$tree:.gitignore" | sed '/^# >>> TagForce-Duo/,/^# <<< TagForce-Duo/d'; cat -- "$publish/gitignore.txt"; } |
        git hash-object -w --stdin
}

# Source tree plus the publication files of HEAD: tagforce/, .github files that duo-v0.13.0 does not
# have, and the .gitignore block.
compose_tree() {
    local source=$1 index tree
    index=$(mktemp "$repo/.git/tagforce-index.XXXXXX")
    rm -f -- "$index"
    GIT_INDEX_FILE=$index git read-tree "$source"
    git ls-tree -r --full-tree HEAD | while IFS=$'\t' read -r meta path; do
        case $path in
            tagforce/*) printf '%s\t%s\n' "$meta" "$path" ;;
            .github/*) git cat-file -e "$base:$path" 2>/dev/null || printf '%s\t%s\n' "$meta" "$path" ;;
        esac
    done | GIT_INDEX_FILE=$index git update-index --index-info
    GIT_INDEX_FILE=$index git update-index --cacheinfo "100644,$(gitignore_blob "$source"),.gitignore"
    tree=$(GIT_INDEX_FILE=$index git write-tree)
    rm -f -- "$index"
    printf '%s' "$tree"
}

# Moves main to a new commit and the work tree with it (refuses if anything changed meanwhile).
advance() {
    local old=$1 new=$2
    git read-tree -m -u "$old" "$new"
    git update-ref -m "tagforce-sync" refs/heads/main "$new" "$old"
}

run_check() {
    local args=("$repo" --base "$base")
    [[ -n ${1:-} ]] && args+=(--patches "$1")
    [[ -f $private_words ]] && args+=(--private-words "$private_words")
    [[ -n ${2:-} ]] && args+=(--tree "$2")
    python3 "$publish/tagforce/tools/check-publication.py" "${args[@]}"
}

case $command in
source)
    version=${3:-}
    [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "Version wie 0.3.2 angeben."
    dir=$(cd -- "${4:-$project/patches}" && pwd -P)
    body=${5:-}
    check_repo
    check_patches "$dir"
    source=$(source_tree "$dir")
    tree=$(compose_tree "$source")
    old=$(git rev-parse HEAD)
    if [[ $tree == "$(git rev-parse HEAD^{tree})" ]]; then
        printf 'Quelle unverändert (Tree %s).\n' "$source"
        exit 0
    fi
    combined=$(cat -- "$dir/ppsspp-duo-tagforce3.patch" "$dir/ppsspp-duo-test-apk.patch" | sha256sum)
    message=$(mktemp)
    {
        printf 'TagForce-Duo %s\n\n' "$version"
        [[ -n $body ]] && { cat -- "$body"; printf '\n'; }
        printf 'Generated from the released patches of TagForce-Duo %s on duo-v0.13.0:\n' "$version"
        sed 's/^/  /' "$dir/SHA256SUMS.txt"
        printf '  combined %s\n' "${combined%% *}"
        printf 'Source tree (without tagforce/ and the publication files): %s' "$source"
        printf '%s\n' "$trailer"
    } > "$message"
    new=$(git commit-tree "$tree" -p "$old" -F "$message")
    rm -f -- "$message"
    advance "$old" "$new"
    run_check "$dir"
    printf 'Commit %s: TagForce-Duo %s, Quelltree %s\n' "${new:0:12}" "$version" "$source"
    ;;
files)
    check_repo
    work=$(git rev-parse --show-toplevel)
    rm -rf -- "$work/tagforce"
    mkdir -p -- "$work/tagforce/docs"
    cp -R -- "$publish/tagforce/." "$work/tagforce/"
    for pair in ANALYSE.md:ANALYSE.de.md ARCHITEKTUR.md:ARCHITEKTUR.de.md LIZENZEN.md:LIZENZEN.de.md; do
        cp -- "$project/${pair%%:*}" "$work/tagforce/docs/${pair##*:}"
    done
    cp -R -- "$project/cocoon" "$work/tagforce/cocoon"
    mkdir -p -- "$work/tagforce/tools" "$work/tagforce/tests"
    find "$project/tools" -maxdepth 1 -type f ! -name '*.pyc' -exec cp -- {} "$work/tagforce/tools/" \;
    find "$project/tests" -maxdepth 1 -type f ! -name '*.pyc' -exec cp -- {} "$work/tagforce/tests/" \;
    python3 "$publish/sanitize.py" "$work" || { git checkout -q -- .; git clean -qfd -- tagforce .github; die "Bereinigung fehlgeschlagen, nichts übernommen."; }
    # .github: our own files only; the manifest lets files removed from publish/github disappear.
    manifest="$work/tagforce/.github-files"
    if git cat-file -e HEAD:tagforce/.github-files 2>/dev/null; then
        git show HEAD:tagforce/.github-files | while IFS= read -r path; do
            [[ -n $path ]] && ! git cat-file -e "$base:$path" 2>/dev/null && rm -f -- "$work/$path"
        done
    fi
    (cd -- "$publish/github" && find . -type f | sed 's#^\./#.github/#' | sort) > "$manifest"
    while IFS= read -r path; do
        git cat-file -e "$base:$path" 2>/dev/null && die "publish/github würde Upstream-Datei $path ersetzen."
        mkdir -p -- "$(dirname -- "$work/$path")"
        cp -- "$publish/github/${path#.github/}" "$work/$path"
    done < "$manifest"
    git cat-file blob "$(gitignore_blob HEAD)" > "$work/.gitignore"
    git add -A -- tagforce .github .gitignore
    if git diff --cached --quiet; then
        printf 'Projektdateien unverändert.\n'
        exit 0
    fi
    run_check "" "$(git write-tree)" || { git reset -q; git checkout -q -- .; git clean -qfd -- tagforce .github; die "Prüfung fehlgeschlagen, nichts übernommen."; }
    if [[ -n ${3:-} ]]; then
        { cat -- "$3"; printf '%s\n' "$trailer"; } | git commit -q -F -
        printf 'Commit %s: %s\n' "$(git rev-parse --short=12 HEAD)" "$(head -1 -- "$3")"
        exit 0
    fi
    git commit -q -F - <<EOF
TagForce-Duo: project files (README, docs, CI, tools, tests)

Copied from the TagForce-Duo project by tools/github-sync.sh: .github/README.md
(English) and README.de.md, contributing, security, issue and pull request
templates, the test workflow, and tagforce/ with changelog, roadmap, build and
release guides, license notes, Cocoon configuration, analysis, tools and tests.
No game data, saves, RAM dumps, keys or local paths.${trailer}
EOF
    printf 'Commit %s: Projektdateien\n' "$(git rev-parse --short=12 HEAD)"
    ;;
check)
    dir=${3:-}
    [[ -n $dir ]] && { dir=$(cd -- "$dir" && pwd -P); check_patches "$dir"; }
    run_check "$dir"
    ;;
tag)
    version=${3:-}
    [[ ${4:-} == --device-approved ]] || die "Tags nur nach der Gerätefreigabe: --device-approved angeben."
    [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "Version wie 0.3.2 angeben."
    commit=$(git log --format=%H -1 --grep="^TagForce-Duo $version\$" main)
    [[ -n $commit ]] || die "Kein Quell-Commit für $version auf main."
    git rev-parse -q --verify "refs/tags/tagforce-v$version" >/dev/null && die "Tag tagforce-v$version gibt es schon."
    git tag -a "tagforce-v$version" -m "TagForce-Duo $version" "$commit"
    printf 'Tag tagforce-v%s auf %s (lokal, nicht gepusht).\n' "$version" "${commit:0:12}"
    ;;
*) usage ;;
esac
