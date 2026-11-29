#!/usr/bin/env python3
#
# Book's Story — free and open-source Material You eBook reader.
# Copyright (C) 2026 derand
# SPDX-License-Identifier: GPL-3.0-only
#
"""Pin the GitHub Actions in .github/workflows by commit SHA, and keep the pins honest.

A tag such as `@v5` is a movable git ref: whoever controls the action's
repository can point it at other code, which would then run with the job's
permissions. A commit SHA cannot be moved. Each pinned line keeps the release
it stands for in a comment:

    uses: actions/checkout@<40-hex sha>  # v5.0.0

Updates are manual on purpose: run `check`, read the compare links, then
`update` and commit. Nothing here commits or pushes.

    scripts/pin-actions.py [check]                  report, change nothing
    scripts/pin-actions.py pin                      replace tag refs (@v5) with SHAs
    scripts/pin-actions.py update [ACTION ...]      newest release in the same major
    scripts/pin-actions.py update ACTION --to TAG   any release, e.g. a new major

`check` exits 1 if a line is not pinned, has no release comment, or its
release tag no longer points at the pinned commit (the tag was moved or
deleted — find out why before updating). Needs `gh`, logged in.
"""

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

WORKFLOWS = Path(__file__).resolve().parent.parent / ".github" / "workflows"

USES = re.compile(
    r"^(?P<head>\s*(?:-\s+)?uses:\s*)"
    r"(?P<action>[\w.-]+/[\w.-]+(?:/[\w./-]+)?)"
    r"@(?P<ref>[^\s#]+)"
    r"(?:\s+#\s*(?P<comment>\S+))?"
    r"(?P<rest>.*)$"
)
SHA = re.compile(r"^[0-9a-f]{40}$")
RELEASE = re.compile(r"^v(\d+)\.(\d+)\.(\d+)$")
MAJOR = re.compile(r"^v(\d+)(?:\.\d+)*$")


def gh_api(path, pages=False):
    command = ["gh", "api", path] + (["--paginate", "--slurp"] if pages else [])
    result = subprocess.run(command, capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit(f"gh api {path} failed: {result.stderr.strip()}")
    data = json.loads(result.stdout)
    # --slurp wraps each page in an outer array.
    return [item for page in data for item in page] if pages else data


class Repo:
    """The tags of one action repository, fetched once."""

    def __init__(self, name):
        self.name = name
        refs = gh_api(f"repos/{name}/git/matching-refs/tags/", pages=True)
        self.tags = {
            r["ref"].removeprefix("refs/tags/"): (r["object"]["type"], r["object"]["sha"])
            for r in refs
        }
        self.commits = {}

    def commit(self, tag):
        """The commit a tag points at, through an annotated tag; None if the tag is gone."""
        if tag not in self.commits:
            if tag not in self.tags:
                self.commits[tag] = None
            else:
                kind, sha = self.tags[tag]
                while kind == "tag":
                    obj = gh_api(f"repos/{self.name}/git/tags/{sha}")
                    kind, sha = obj["object"]["type"], obj["object"]["sha"]
                self.commits[tag] = sha
        return self.commits[tag]

    def releases(self, major=None):
        found = []
        for tag in self.tags:
            m = RELEASE.match(tag)
            if m and (major is None or int(m.group(1)) == major):
                found.append((tuple(map(int, m.groups())), tag))
        return [tag for _, tag in sorted(found)]

    def compare(self, old, new):
        return f"https://github.com/{self.name}/compare/{old}...{new}"


def major_of(tag):
    m = MAJOR.match(tag or "")
    return int(m.group(1)) if m else None


class Line:
    def __init__(self, path, index, match):
        self.path, self.index, self.match = path, index, match
        self.action = match["action"]
        self.repo_name = "/".join(self.action.split("/")[:2])
        self.ref, self.comment = match["ref"], match["comment"]

    @property
    def where(self):
        return f"{self.path.name}:{self.index + 1}"

    def pinned(self, sha, tag):
        m = self.match
        return f"{m['head']}{self.action}@{sha}  # {tag}{m['rest']}"


def scan():
    files = {}
    lines = []
    for path in sorted(WORKFLOWS.glob("*.y*ml")):
        text = path.read_text().splitlines(keepends=False)
        files[path] = text
        for i, line in enumerate(text):
            m = USES.match(line)
            if m:
                lines.append(Line(path, i, m))
    return files, lines


def write(files, changed):
    for path in sorted({line.path for line, _ in changed}):
        text = files[path]
        for line, new in changed:
            if line.path == path:
                text[line.index] = new
        path.write_text("\n".join(text) + "\n")


def pin_target(line, repo):
    """The commit a moving tag (@v5) is at now, and the exact release (v5.x.y) it stands for."""
    sha = repo.commit(line.ref)
    if sha is None:
        sys.exit(f"{line.where}: {line.action} has no tag {line.ref}")
    same = [t for t in repo.releases(major_of(line.ref)) if repo.commit(t) == sha]
    if not same:
        sys.exit(f"{line.where}: no vX.Y.Z release of {line.action} is at {line.ref} ({sha[:8]})")
    return sha, same[-1]


def cmd_check(lines, repos):
    problems = 0
    for line in lines:
        repo = repos[line.repo_name]
        if not SHA.match(line.ref):
            sha, tag = pin_target(line, repo)
            print(f"{line.where}  {line.action}@{line.ref}  NOT PINNED — `pin` would use {tag}  {sha}")
            problems += 1
            continue
        if not line.comment:
            print(f"{line.where}  {line.action}@{line.ref[:8]}  NO RELEASE COMMENT")
            problems += 1
            continue
        now = repo.commit(line.comment)
        if now is None:
            status = "TAG DELETED  !!!"
            problems += 1
        elif now != line.ref:
            status = f"TAG MOVED → now {now[:8]}  !!!"
            problems += 1
        else:
            status = "ok"
        print(f"{line.where}  {line.action}  {line.comment}  {line.ref[:8]}  {status}")

        major = major_of(line.comment)
        same = repo.releases(major)
        newest = repo.releases()
        if same and same[-1] != line.comment:
            print(f"    newer in v{major}: {same[-1]}  {repo.compare(line.comment, same[-1])}")
        if newest and major_of(newest[-1]) != major:
            print(f"    new major: {newest[-1]}  {repo.compare(line.comment, newest[-1])}")
    return 1 if problems else 0


def cmd_pin(files, lines, repos):
    changed = []
    for line in lines:
        if SHA.match(line.ref):
            continue
        repo = repos[line.repo_name]
        sha, tag = pin_target(line, repo)
        print(f"{line.where}  {line.action}@{line.ref} → {tag}  {sha}")
        changed.append((line, line.pinned(sha, tag)))
    write(files, changed)
    if not changed:
        print("Nothing to pin.")
    return 0


def cmd_update(files, lines, repos, actions, to):
    if to and len(actions) != 1:
        sys.exit("--to needs exactly one ACTION")
    known = {line.action for line in lines}
    for a in actions:
        if a not in known:
            sys.exit(f"{a} is not used in {WORKFLOWS}")
    changed, report = [], []
    for line in lines:
        if actions and line.action not in actions:
            continue
        if not SHA.match(line.ref) or not line.comment:
            sys.exit(f"{line.where}: {line.action} is not pinned with a release comment — run `pin`/`check` first")
        repo = repos[line.repo_name]
        # Never carry a moved tag forward: its new commit is exactly what pinning guards against.
        if repo.commit(line.comment) != line.ref:
            sys.exit(f"{line.where}: {line.action}'s tag {line.comment} no longer points at the pinned "
                     f"{line.ref[:8]} — find out why (see `check`) before updating")
        if to:
            if not RELEASE.match(to):
                sys.exit(f"--to wants a vX.Y.Z release, not {to}")
            target = to
        else:
            same = repo.releases(major_of(line.comment))
            if not same:
                continue
            target = same[-1]
        sha = repo.commit(target)
        if sha is None:
            sys.exit(f"{line.action} has no tag {target}")
        if sha == line.ref and target == line.comment:
            continue
        report.append(f"{line.where}  {line.action}  {line.comment} → {target}  {sha}\n"
                      f"    review: {repo.compare(line.comment, target)}")
        changed.append((line, line.pinned(sha, target)))
    # Only now: one refused line above leaves every file and the output untouched.
    if report:
        print("\n".join(report))
    write(files, changed)
    if not changed:
        print("Everything is at its newest release.")
    return 0


def main():
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("command", nargs="?", default="check", choices=["check", "pin", "update"])
    parser.add_argument("actions", nargs="*", metavar="ACTION", help="e.g. actions/checkout (update only)")
    parser.add_argument("--to", metavar="TAG", help="the release to move ACTION to (update only)")
    args = parser.parse_args()
    if args.command != "update" and (args.actions or args.to):
        parser.error("ACTION and --to go with `update` only")

    files, lines = scan()
    if not lines:
        sys.exit(f"No `uses: owner/repo@ref` lines in {WORKFLOWS}")
    repos = {name: Repo(name) for name in sorted({line.repo_name for line in lines})}

    if args.command == "check":
        return cmd_check(lines, repos)
    if args.command == "pin":
        return cmd_pin(files, lines, repos)
    return cmd_update(files, lines, repos, args.actions, args.to)


if __name__ == "__main__":
    sys.exit(main())
