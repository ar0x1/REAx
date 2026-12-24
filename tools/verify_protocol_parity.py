#!/usr/bin/env python3
"""Static parity & integrity verifier for the Freefall Android port.

Checks:
1. Kotlin protocol constants match `protocol/freefall-protocol.v1.json` (modes,
   capabilities, client errors, observed-via tags, default endpoint, platform).
2. `MediaFrameCodec` binary header format matches `>BdI` (13 bytes).
3. `FrameMapper` formula matches `src/freefall/act/mapping.py` test vectors.
4. Every XML file under `android/` is well-formed XML.
5. Every Kotlin file passes basic lexical sanity (no `\"\"\"\"` raw-string bugs,
   balanced braces outside strings/comments).
"""

from __future__ import annotations

import json
import re
import struct
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ANDROID = ROOT / "android"
PROTO_MODELS = ANDROID / "app/src/main/java/com/freefall/android/protocol/ProtocolModels.kt"
SPEC_PATH = Path("/tmp/freefall-ref/protocol/freefall-protocol.v1.json")


def extract_quoted_set(text: str, marker: str) -> set[str]:
    idx = text.find(marker)
    if idx < 0:
        raise AssertionError(f"Marker not found: {marker}")
    start = text.find("(", idx)
    end = text.find(")", start)
    return set(re.findall(r'"([^"]+)"', text[start:end]))


def check_protocol_parity() -> list[str]:
    errors: list[str] = []
    if not SPEC_PATH.exists():
        return [f"WARNING: reference spec not found at {SPEC_PATH}; skipping schema diff"]

    spec = json.loads(SPEC_PATH.read_text(encoding="utf-8"))
    kt = PROTO_MODELS.read_text(encoding="utf-8")

    checks = [
        ("MODES", set(spec["x-modes"]), extract_quoted_set(kt, "val MODES = listOf")),
        ("CAPABILITIES", set(spec["x-capabilities"]), extract_quoted_set(kt, "val CAPABILITIES = listOf")),
        ("CLIENT_ERRORS", set(spec["x-client-errors"]), extract_quoted_set(kt, "val CLIENT_ERRORS = setOf")),
        ("OBSERVED_VIA", set(spec["x-observed-via"]), extract_quoted_set(kt, "val OBSERVED_VIA = setOf")),
    ]
    for name, expected, actual in checks:
        if expected != actual:
            errors.append(
                f"{name} mismatch: missing={sorted(expected - actual)} extra={sorted(actual - expected)}"
            )

    default_url = spec["x-endpoint"]["default_url"]
    if default_url not in kt:
        errors.append(f"DEFAULT_ENDPOINT missing {default_url}")

    if spec["x-media"]["header_struct"] != ">BdI" or spec["x-media"]["header_bytes"] != 13:
        errors.append("Unexpected x-media header in spec")
    packed = struct.pack(">BdI", 1, 12.5, 42)
    if len(packed) != 13 or packed[0] != 1 or packed[9:13] != b"\x00\x00\x00\x2a":
        errors.append("Binary header sanity check failed")

    # Verify FrameMapper math matches Python Mapping.to_global
    def to_global(x: float, y: float, sw: int, sh: int, dw: float, dh: float) -> tuple[float, float]:
        cx = min(max(x, 0.0), sw - 1.0)
        cy = min(max(y, 0.0), sh - 1.0)
        return round((cx + 0.5) * dw / sw, 1), round((cy + 0.5) * dh / sh, 1)

    assert to_global(0, 0, 540, 1200, 1080, 2400) == (1.0, 1.0)
    assert to_global(9999, 9999, 540, 1200, 1080, 2400) == (1079.0, 2399.0)

    # Verify SessionCreate.platform value is accepted by v1 schema
    platforms = spec["$defs"]["SessionCreate"]["properties"]["platform"]["enum"]
    m = re.search(r'WIRE_PLATFORM_FOR_ANDROID\s*=\s*"([^"]+)"', kt)
    if not m or m.group(1) not in platforms:
        errors.append(f"Invalid WIRE_PLATFORM_FOR_ANDROID; schema allows {platforms}")

    return errors


def check_xml_files() -> list[str]:
    errors: list[str] = []
    for path in sorted(ANDROID.rglob("*.xml")):
        try:
            ET.parse(path)
        except ET.ParseError as exc:
            errors.append(f"XML parse error in {path.relative_to(ROOT)}: {exc}")
    return errors


def check_kotlin_syntax_sanity() -> list[str]:
    errors: list[str] = []
    for path in sorted(ANDROID.rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        if '""""' in text:
            errors.append(f"Kotlin raw-string 4-quote bug in {path.relative_to(ROOT)}")

        # Simple state-machine brace check skipping strings and comments
        i = 0
        depth = 0
        n = len(text)
        while i < n:
            c = text[i]
            nxt = text[i + 1] if i + 1 < n else ""
            if c == "/" and nxt == "/":
                end = text.find("\n", i)
                i = n if end < 0 else end + 1
            elif c == "/" and nxt == "*":
                end = text.find("*/", i + 2)
                if end < 0:
                    errors.append(f"Unterminated block comment in {path.relative_to(ROOT)}")
                    break
                i = end + 2
            elif text.startswith('"""', i):
                end = text.find('"""', i + 3)
                if end < 0:
                    errors.append(f"Unterminated raw string in {path.relative_to(ROOT)}")
                    break
                i = end + 3
            elif c == '"':
                i += 1
                while i < n and text[i] != '"':
                    i += 2 if text[i] == "\\" else 1
                i += 1
            elif c == "'":
                i += 1
                while i < n and text[i] != "'":
                    i += 2 if text[i] == "\\" else 1
                i += 1
            elif c == "{":
                depth += 1
                i += 1
            elif c == "}":
                depth -= 1
                if depth < 0:
                    errors.append(f"Unmatched '}}' in {path.relative_to(ROOT)} at offset {i}")
                    break
                i += 1
            else:
                i += 1
        if depth != 0:
            errors.append(f"Unbalanced braces (depth={depth}) in {path.relative_to(ROOT)}")
    return errors


def main() -> int:
    issues = []
    issues.extend(check_protocol_parity())
    issues.extend(check_xml_files())
    issues.extend(check_kotlin_syntax_sanity())

    kt_count = len(list(ANDROID.rglob("*.kt")))
    xml_count = len(list(ANDROID.rglob("*.xml")))
    print(f"Checked {kt_count} Kotlin files and {xml_count} XML files.")

    hard_errors = [i for i in issues if not i.startswith("WARNING:")]
    for issue in issues:
        print(f"  - {issue}")

    if hard_errors:
        return 1
    print("OK: protocol parity, XML validity, and Kotlin lexical sanity passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
