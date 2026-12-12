"""Reject duplicate names, invalid encoding, or nonstandard constants before Java validation."""

import json
from pathlib import Path


def unique_object(pairs):
    result = {}
    for name, value in pairs:
        if name in result:
            raise ValueError(f"Duplicate JSON key: {name}")
        result[name] = value
    return result


def invalid_constant(value):
    raise ValueError(f"Invalid JSON constant: {value}")


for name in ("manifest.json", "parser_rules.json", "address_rules.json", "tests/parser_tests.json"):
    path = Path(__file__).resolve().parent.parent / name
    json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique_object,
               parse_constant=invalid_constant)
