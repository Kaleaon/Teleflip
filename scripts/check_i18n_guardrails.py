#!/usr/bin/env python3
"""CI guardrail flagging hardcoded English literals in custom LabeledInputView
XML attributes (app:inputLabel, app:inputHint) and MenuOption titles.
"""

from __future__ import annotations

import glob
import re
import sys

ATTR_RE = re.compile(r'app:(inputLabel|inputHint)="([^"]*)"')
MENU_OPT_RE = re.compile(r"\bMenuOption\s*\(")


def check_layouts() -> list[str]:
    violations: list[str] = []
    for path in sorted(glob.glob("app/src/main/res/layout/*.xml")):
        with open(path, encoding="utf-8") as fh:
            for lineno, line in enumerate(fh, start=1):
                for match in ATTR_RE.finditer(line):
                    attr, value = match.groups()
                    if not value or value.startswith("@string/") or value.startswith("@android:string/"):
                        continue
                    violations.append(f"{path}:{lineno}: hardcoded app:{attr}=\"{value}\"")
    return violations


def _extract_call_args(source: str, open_paren_idx: int) -> str:
    depth = 0
    in_str = False
    escape = False
    start = open_paren_idx + 1
    for i in range(open_paren_idx, len(source)):
        ch = source[i]
        if in_str:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == '"':
                in_str = False
            continue
        if ch == '"':
            in_str = True
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return source[start:i]
    return source[start:]


def _split_top_level_args(args_str: str) -> list[str]:
    parts: list[str] = []
    depth = 0
    in_str = False
    escape = False
    cur_start = 0
    for i, ch in enumerate(args_str):
        if in_str:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == '"':
                in_str = False
            continue
        if ch == '"':
            in_str = True
        elif ch in "({[":
            depth += 1
        elif ch in ")}]":
            depth -= 1
        elif ch == "," and depth == 0:
            parts.append(args_str[cur_start:i].strip())
            cur_start = i + 1
    tail = args_str[cur_start:].strip()
    if tail:
        parts.append(tail)
    return parts


def _title_expr(args: list[str]) -> str | None:
    for arg in args:
        if re.match(r"^title\s*=", arg):
            return re.sub(r"^title\s*=\s*", "", arg).strip()
    if len(args) >= 2:
        return args[1].strip()
    return None


def _is_hardcoded_string_expr(expr: str) -> bool:
    # Allow expressions backed by Android resources or UiText.
    if (
        "getString(" in expr
        or "R.string." in expr
        or "R.plurals." in expr
        or "UiText." in expr
    ):
        return False
    # Flag direct string literals or string templates containing letters.
    if expr.startswith('"') and expr.endswith('"'):
        inner = expr[1:-1]
        if re.search(r"[A-Za-z]", inner):
            return True
    return False


def check_menu_options() -> list[str]:
    violations: list[str] = []
    for path in sorted(glob.glob("app/src/main/java/com/teleflip/app/ui/*.kt")):
        with open(path, encoding="utf-8") as fh:
            source = fh.read()
        for match in MENU_OPT_RE.finditer(source):
            open_paren = match.end() - 1
            args_str = _extract_call_args(source, open_paren)
            args = _split_top_level_args(args_str)
            title = _title_expr(args)
            if title and _is_hardcoded_string_expr(title):
                lineno = source.count("\n", 0, match.start()) + 1
                snippet = title.replace("\n", " ")[:80]
                violations.append(f"{path}:{lineno}: hardcoded MenuOption title: {snippet}")
    return violations


def main() -> int:
    violations = check_layouts() + check_menu_options()
    if violations:
        print(f"Found {len(violations)} i18n guardrail violation(s):", file=sys.stderr)
        for v in violations:
            print(f"  - {v}", file=sys.stderr)
        return 1
    print("i18n guardrails passed: 0 hardcoded LabeledInputView attributes or MenuOption titles.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
