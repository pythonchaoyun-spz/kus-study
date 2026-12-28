#!/usr/bin/env python3
"""CI gate for figure harness results. Usage: check_figure_results.py <out_dir>"""
import json
import os
import sys

MATRIX_FILE = "m_fix_960.json"
FIXTURE_FILES = ("fx_FIT_0_34.json", "fx_FIT_34_68.json")
MATRIX_ROWS = 28
FIXTURE_ROWS = 68
FIXTURE_MIN_PASS = 57
KNOWN_IDS = {
    "C_two_figures",
    "C_figure_mid_chapter",
    "C_figure_at_end",
    "D_caption_longer_than_page",
    "C_huge_natural_with_long_caption",
}
KNOWN_PREFIX = "B_T1_cap"


def is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def is_zero(value):
    return is_number(value) and value == 0


def under_one(value):
    return is_number(value) and value < 1


def is_known(row_id):
    return row_id in KNOWN_IDS or row_id.startswith(KNOWN_PREFIX)


def load_rows(out_dir, name, errors):
    """Return the list of row objects, or [] and record an error."""
    path = os.path.join(out_dir, name)
    try:
        with open(path, encoding="utf-8") as handle:
            data = json.load(handle)
    except (OSError, ValueError) as exc:
        errors.append(f"{name}: missing or unreadable ({exc})")
        return []
    if not isinstance(data, list) or not data:
        errors.append(f"{name}: empty or not a JSON array")
        return []
    if not all(isinstance(row, dict) for row in data):
        errors.append(f"{name}: contains a non-object row")
        return []
    return data


def matrix_row_passes(row):
    clip = row.get("clip")
    return (
        row.get("same") is True
        and is_zero(row.get("hint"))
        and is_zero(row.get("narrow"))
        and isinstance(clip, list)
        and len(clip) == 0
        and under_one(row.get("dist"))
    )


def fixture_row_passes(row):
    return bool(
        "err" not in row
        and row.get("same")
        and row.get("capFull")
        and not row.get("capPart")
        and not row.get("imgPart")
        and is_zero(row.get("stranded"))
        and under_one(row.get("dist"))
    )


def main(argv):
    if len(argv) != 2:
        print("usage: check_figure_results.py <out_dir>")
        print("GATE: FAIL")
        return 2

    out_dir = argv[1]
    errors = []

    matrix = load_rows(out_dir, MATRIX_FILE, errors)
    matrix_passed = 0
    for row in matrix:
        if matrix_row_passes(row):
            matrix_passed += 1
        else:
            print(f"FAIL matrix {json.dumps(row)}")
    if len(matrix) != MATRIX_ROWS:
        errors.append(f"matrix row count {len(matrix)}, expected {MATRIX_ROWS}")
    if matrix_passed != len(matrix):
        errors.append(f"matrix has {len(matrix) - matrix_passed} failing rows")

    fixture = []
    for name in FIXTURE_FILES:
        fixture.extend(load_rows(out_dir, name, errors))
    fixture_passed = 0
    known_failed = []
    improved = []
    unknown_failed = []
    for row in fixture:
        row_id = str(row.get("id", "<no id>"))
        if fixture_row_passes(row):
            fixture_passed += 1
            if is_known(row_id):
                improved.append(row_id)
        else:
            print(f"FAIL fixture {json.dumps(row)}")
            (known_failed if is_known(row_id) else unknown_failed).append(row_id)
    if len(fixture) != FIXTURE_ROWS:
        errors.append(f"fixture row count {len(fixture)}, expected {FIXTURE_ROWS}")
    if fixture_passed < FIXTURE_MIN_PASS:
        errors.append(f"fixture passes {fixture_passed}, minimum {FIXTURE_MIN_PASS}")
    if unknown_failed:
        errors.append(f"unknown fixture failures: {','.join(unknown_failed)}")

    for error in errors:
        print(f"ERROR {error}")
    print(
        f"matrix {matrix_passed}/{MATRIX_ROWS} "
        f"fixture {fixture_passed}/{FIXTURE_ROWS} "
        f"known={','.join(known_failed) or '-'} "
        f"improved={','.join(improved) or '-'}"
    )
    print("GATE: FAIL" if errors else "GATE: PASS")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
