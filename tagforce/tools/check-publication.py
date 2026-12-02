#!/usr/bin/env python3
"""Publication check for the TagForce-Duo fork.

Looks at everything a tree adds or changes against duo-v0.13.0 and at the metadata of the new commits:
no game data (ISO, PRX, EHP, CIP, GIM, saves, save states), no RAM dumps, no keys or passwords, no
binaries or large files, no local paths, private network addresses or e-mail addresses. Words that must
never appear (names, host names) are read from a local file passed with --private-words, so the list
itself is never published. With --patches the source outside the publication files (tagforce/, our own
.github files, the marked .gitignore block) must equal duo-v0.13.0 plus both patches.

Exit status 0 when nothing was found.
"""
import argparse
import os
import re
import subprocess
import sys
import tempfile

FORBIDDEN_SUFFIXES = {
    '.iso', '.cso', '.chd', '.pbp', '.prx', '.ehp', '.cip', '.gim', '.bin', '.ram', '.state', '.ppst',
    '.sfo', '.p12', '.pfx', '.jks', '.keystore', '.pem', '.key', '.apk', '.aab', '.so', '.dll', '.zip',
    '.7z', '.rar', '.tar', '.gz', '.jpg', '.jpeg', '.png', '.webp',
}
FORBIDDEN_NAMES = {'DATA0', 'DATA.BIN', 'ICON0.PNG', 'PIC1.PNG', 'PARAM.SFO', 'BOOT.BIN', 'EBOOT.BIN',
                   'local.properties', 'keystore.properties', 'signing.properties'}
FORBIDDEN_PARTS = {'SAVEDATA', 'PPSSPP_STATE', '.local', 'probe', 'fedora-build'}
MAX_BYTES = 1024 * 1024
TEXT_PATTERNS = [
    ('privater Schlüssel', re.compile(r'-----BEGIN [A-Z ]*PRIVATE KEY-----')),
    ('Passwort', re.compile(r'(?i)\b(storePassword|keyPassword|password|passwort)\s*[:=]\s*["\']?[^\s"\'$<{]{4,}')),
    ('lokaler Pfad', re.compile(r'(/home/[a-z_][a-z0-9_-]+/|/Users/[A-Za-z]|[A-Z]:\\Users\\|/mnt/[A-Za-z]+/)')),
    ('private IP-Adresse', re.compile(r'\b(192\.168\.\d{1,3}\.\d{1,3}|10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})\b')),
    ('Zugangstoken', re.compile(r'\b(ghp|gho|ghs|github_pat)_[A-Za-z0-9_]{20,}')),
]
EMAIL = re.compile(r'[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}')
ALLOWED_EMAIL = re.compile(r'(@users\.noreply\.github\.com|@example\.(invalid|com|org)|^noreply@anthropic\.com)$')


def git(repo, *args, data=None, env=None):
    return subprocess.run(('git', '-C', repo, *args), input=data, capture_output=True, check=True,
                          env=env).stdout


def publication_path(base_paths, path):
    return path.startswith('tagforce/') or path == '.gitignore' or (path.startswith('.github/') and path not in base_paths)


def source_tree_of(repo, base, commit):
    """Tree of COMMIT without tagforce/, our own .github files and the marked .gitignore block."""
    base_paths = set(git(repo, 'ls-tree', '-r', '--name-only', '--full-tree', base).decode().splitlines())
    with tempfile.TemporaryDirectory() as temp:
        env = dict(os.environ, GIT_INDEX_FILE=os.path.join(temp, 'index'))
        git(repo, 'read-tree', commit, env=env)
        paths = git(repo, 'ls-files', '-z', env=env).decode().split('\0')
        drop = [p for p in paths if p and (p.startswith('tagforce/') or (p.startswith('.github/') and p not in base_paths))]
        if drop:
            git(repo, 'update-index', '--force-remove', '-z', '--stdin', data='\0'.join(drop).encode() + b'\0', env=env)
        ignore = git(repo, 'cat-file', 'blob', f'{commit}:.gitignore').decode('utf-8')
        ignore = re.sub(r'(?ms)^# >>> TagForce-Duo.*?^# <<< TagForce-Duo[^\n]*\n?', '', ignore)
        blob = git(repo, 'hash-object', '-w', '--stdin', data=ignore.encode('utf-8')).decode().strip()
        git(repo, 'update-index', '--cacheinfo', f'100644,{blob},.gitignore', env=env)
        return git(repo, 'write-tree', env=env).decode().strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('repo')
    parser.add_argument('--base', default='341cf6d64500a5df196d8c36a9f7b8f29e4f7798')
    parser.add_argument('--tree', default='HEAD', help='tree or commit to check (default HEAD)')
    parser.add_argument('--patches', help='folder with both patches: source must equal base + patches')
    parser.add_argument('--private-words', help='local file, one word per line (never published)')
    parser.add_argument('--skip-commits', action='store_true', help='files only (CI: merge commits made by GitHub)')
    parser.add_argument('--source-tree', metavar='COMMIT', help='print the source tree of COMMIT without the publication '
                        'files (compare with the release notes) and exit')
    args = parser.parse_args()
    repo, base = args.repo, args.base
    if args.source_tree:
        print(source_tree_of(repo, base, args.source_tree))
        return 0
    findings = []
    words = []
    if args.private_words and os.path.exists(args.private_words):
        with open(args.private_words, encoding='utf-8') as f:
            for line in f:
                word = line.strip()
                if not word or word.startswith('#'):
                    continue
                # Whole words; a word with capitals matches only that exact spelling, not its upper-case form.
                flags = 0 if word != word.lower() else re.IGNORECASE
                words.append(re.compile(r'(?<![A-Za-z0-9])' + re.escape(word) + r'(?![A-Za-z0-9])', flags))

    def text_findings(path, text):
        for name, pattern in TEXT_PATTERNS:
            for match in pattern.finditer(text):
                findings.append(f'{path}: {name}: {match.group(0)[:60]}')
        for match in EMAIL.finditer(text):
            if not ALLOWED_EMAIL.search(match.group(0)):
                findings.append(f'{path}: E-Mail-Adresse: {match.group(0)}')
        for word in words:
            for match in word.finditer(text):
                line = text.count('\n', 0, match.start()) + 1
                findings.append(f'{path}:{line}: privates Wort aus der lokalen Liste')

    changes = git(repo, 'diff', '--no-renames', '--name-status', '-z', base, args.tree).split(b'\0')
    checked = 0
    for status, path in zip(changes[0::2], changes[1::2]):
        status, path = status.decode(), path.decode()
        if status == 'D':
            continue
        checked += 1
        parts = path.split('/')
        name = parts[-1]
        suffix = os.path.splitext(name)[1].lower()
        if suffix in FORBIDDEN_SUFFIXES or name in FORBIDDEN_NAMES or FORBIDDEN_PARTS.intersection(parts[:-1]):
            findings.append(f'{path}: Dateityp oder Ort nicht für die Veröffentlichung')
        blob = f'{args.tree}:{path}'
        size = int(git(repo, 'cat-file', '-s', blob))
        if size > MAX_BYTES:
            findings.append(f'{path}: {size} Byte (größer als 1 MiB)')
            continue
        content = git(repo, 'cat-file', 'blob', blob)
        if b'\0' in content:
            findings.append(f'{path}: Binärdatei')
            continue
        if status == 'A':
            text_findings(path, content.decode('utf-8', 'replace'))
        else:
            diff = git(repo, 'diff', '--no-renames', '-U0', base, args.tree, '--', path).decode('utf-8', 'replace')
            added = '\n'.join(line[1:] for line in diff.splitlines() if line.startswith('+') and not line.startswith('+++'))
            text_findings(path, added)

    try:
        commit = git(repo, 'rev-parse', '--verify', '-q', args.tree + '^{commit}').decode().strip()
    except subprocess.CalledProcessError:
        commit = ''
    commits = 0
    if commit and not args.skip_commits:
        log = git(repo, 'log', '--format=%H%x00%an%x00%ae%x00%cn%x00%ce%x00%B%x01', f'{base}..{commit}').decode('utf-8', 'replace')
        for entry in filter(None, (e.strip() for e in log.split('\x01'))):
            sha, author, author_mail, committer, committer_mail, body = entry.split('\x00', 5)
            commits += 1
            for mail in (author_mail, committer_mail):
                if not ALLOWED_EMAIL.search(mail):
                    findings.append(f'Commit {sha[:12]}: Adresse {mail} ist keine Noreply-Adresse')
            text_findings(f'Commit {sha[:12]}', '\n'.join((author, committer, body)))

    if args.patches:
        with tempfile.TemporaryDirectory() as temp:
            env = dict(os.environ, GIT_INDEX_FILE=os.path.join(temp, 'index'))
            git(repo, 'read-tree', base, env=env)
            for patch in ('ppsspp-duo-tagforce3.patch', 'ppsspp-duo-test-apk.patch'):
                git(repo, 'apply', '--cached', os.path.join(os.path.abspath(args.patches), patch), env=env)
            source = git(repo, 'write-tree', env=env).decode().strip()
        base_paths = set(git(repo, 'ls-tree', '-r', '--name-only', '--full-tree', base).decode().splitlines())

        def entries(tree):
            out = {}
            for line in git(repo, 'ls-tree', '-r', '--full-tree', '-z', tree).split(b'\0'):
                if line:
                    meta, path = line.decode().split('\t', 1)
                    out[path] = meta
            return out
        expected, actual = entries(source), entries(args.tree)
        for path in sorted(set(expected) | set(actual)):
            if publication_path(base_paths, path):
                continue
            if expected.get(path) != actual.get(path):
                findings.append(f'{path}: weicht von duo-v0.13.0 + Patches ab')
        print(f'Quelle = duo-v0.13.0 + Patches (Tree {source}), Veröffentlichungsdateien ausgenommen')

    for finding in findings:
        print('FUND', finding)
    print(f'{checked} geänderte oder neue Dateien, {commits} Commits geprüft, {len(findings)} Funde')
    return 1 if findings else 0


if __name__ == '__main__':
    sys.exit(main())
