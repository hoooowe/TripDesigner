#!/usr/bin/env python3
"""Deterministic TripDesigner AI regression scorer (standard library only)."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    with path.open(encoding="utf-8") as source:
        for line_number, line in enumerate(source, 1):
            if line.strip():
                try:
                    rows.append(json.loads(line))
                except json.JSONDecodeError as exc:
                    raise ValueError(f"{path}:{line_number}: {exc}") from exc
    return rows


def minutes(value: str | None) -> int | None:
    if not value:
        return None
    try:
        hour, minute = value.split(":", 1)
        return int(hour) * 60 + int(minute)
    except (ValueError, AttributeError):
        return None


def conflict_count(days: list[dict[str, Any]]) -> tuple[int, int]:
    conflicts = 0
    activities = 0
    for day in days:
        ranges: list[tuple[int, int]] = []
        for activity in day.get("activities", []):
            activities += 1
            start = minutes(activity.get("startTime"))
            end = minutes(activity.get("endTime"))
            if start is not None and end is not None and end > start:
                ranges.append((start, end))
        ranges.sort()
        conflicts += sum(current[0] < previous[1] for previous, current in zip(ranges, ranges[1:]))
    return conflicts, activities


def score(case: dict[str, Any], result: dict[str, Any]) -> dict[str, float]:
    days = result.get("days") or []
    required_constraints = set(case.get("constraints") or [])
    satisfied_constraints = set(result.get("constraintsSatisfied") or [])
    required_categories = set(case.get("requiredCategories") or [])
    categories = {
        str(activity.get("category", "")).lower()
        for day in days
        for activity in day.get("activities", [])
    }
    conflicts, activity_count = conflict_count(days)
    max_budget = case.get("maxBudget")
    total_budget = result.get("totalBudget")
    budget_deviation = 0.0
    if max_budget and total_budget is not None:
        budget_deviation = max(0.0, float(total_budget) - float(max_budget)) / float(max_budget)
    factual = int(result.get("factualRecommendations") or 0)
    citations = len(result.get("citations") or [])
    return {
        "date_complete": float(len(days) == int(case["days"])),
        "constraint_rate": (len(required_constraints & satisfied_constraints) / len(required_constraints)
                            if required_constraints else 1.0),
        "conflict_rate": conflicts / max(1, activity_count),
        "budget_deviation": budget_deviation,
        "category_rate": (len(required_categories & categories) / len(required_categories)
                          if required_categories else 1.0),
        "rag_trace_rate": min(1.0, citations / factual) if factual else 1.0,
        "token_usage": float(result.get("tokenUsage") or 0),
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--dataset", type=Path, default=Path(__file__).with_name("ai-trip-eval-dataset.jsonl"))
    parser.add_argument("--results", type=Path, required=True)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--strict", action="store_true", help="return non-zero when a target is missed")
    args = parser.parse_args()

    cases = {row["id"]: row for row in read_jsonl(args.dataset)}
    results = {row["id"]: row for row in read_jsonl(args.results)}
    missing = sorted(set(cases) - set(results))
    if missing:
        raise ValueError("missing result ids: " + ", ".join(missing))

    scored = {case_id: score(case, results[case_id]) for case_id, case in cases.items()}
    aggregate = {
        key: sum(row[key] for row in scored.values()) / len(scored)
        for key in next(iter(scored.values()))
    }
    targets = {
        "date_complete": (">=", 0.95),
        "constraint_rate": (">=", 0.90),
        "conflict_rate": ("<=", 0.02),
        "budget_deviation": ("<=", 0.05),
        "category_rate": (">=", 0.90),
        "rag_trace_rate": (">=", 0.80),
    }
    passed = {
        key: aggregate[key] >= target if operator == ">=" else aggregate[key] <= target
        for key, (operator, target) in targets.items()
    }
    report = {"sampleCount": len(scored), "aggregate": aggregate, "targetsPassed": passed, "samples": scored}
    rendered = json.dumps(report, ensure_ascii=False, indent=2)
    if args.output:
        args.output.write_text(rendered + "\n", encoding="utf-8")
    print(rendered)
    return 1 if args.strict and not all(passed.values()) else 0


if __name__ == "__main__":
    raise SystemExit(main())
