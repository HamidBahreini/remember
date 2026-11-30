"""Generate golden test vectors from py-fsrs for the Kotlin FSRS-6 port in :srs.

The Kotlin tests (srs/src/test/.../Fsrs6ParityTest.kt) replay these vectors and must get the same
states, steps, due times, stability and difficulty as py-fsrs.

Usage (from the project root, inside WSL):
    python3 -m venv tools/fsrs-golden/.venv
    tools/fsrs-golden/.venv/bin/pip install --require-hashes -r tools/fsrs-golden/requirements.txt
    tools/fsrs-golden/.venv/bin/python tools/fsrs-golden/generate.py

Output: srs/src/test/resources/fsrs6-golden.json (committed). The seed is fixed, so the same
py-fsrs version produces the same file again.

File format (compact, to keep the file small):
    sequences[i].config / config2   scheduler settings; "parameters" is left out when they are the defaults
    sequences[i].switch_at          from this review index on, config2 is used (tests leftover steps)
    sequences[i].reviews[j]         [rating, review_us, retrievability_before,
                                     state, step (-1 = none), stability, difficulty, due_us]
    fuzz[k]                         [interval_days, maximum_interval, random_value, fuzzed_days]
Times are microseconds since 1970-01-01 UTC. Fuzzing is off in the sequences, because Python's
random numbers can't be reproduced in Kotlin; the fuzz table pins the random value instead.
"""

from __future__ import annotations

import importlib.metadata
import json
import random
from datetime import datetime, timedelta, timezone
from pathlib import Path

import fsrs.scheduler as fsrs_scheduler
from fsrs import Card, Rating, Scheduler

SEED = 20261125
SEQUENCES = 500
EPOCH = datetime(1970, 1, 1, tzinfo=timezone.utc)
MICROSECOND = timedelta(microseconds=1)
OUTPUT = Path(__file__).resolve().parents[2] / "srs/src/test/resources/fsrs6-golden.json"

DEFAULTS = fsrs_scheduler.DEFAULT_PARAMETERS
LOWER = fsrs_scheduler.LOWER_BOUNDS_PARAMETERS
UPPER = fsrs_scheduler.UPPER_BOUNDS_PARAMETERS

# How ratings are chosen in a sequence: weights for Again, Hard, Good, Easy.
RATING_STYLES = {
    "mixed": (15, 15, 55, 15),
    "again_heavy": (55, 15, 25, 5),
    "easy_heavy": (5, 5, 30, 60),
    "again_only": (1, 0, 0, 0),
    "hard_only": (0, 1, 0, 0),
    "good_only": (0, 0, 1, 0),
    "easy_only": (0, 0, 0, 1),
}
STYLE_WEIGHTS = (60, 12, 8, 5, 5, 5, 5)


def micros(moment: datetime) -> int:
    return (moment - EPOCH) // MICROSECOND


def random_config(rng: random.Random) -> dict:
    config = {
        "desired_retention": rng.choice([0.9, 0.9, 0.9, 0.85, 0.95, 0.8, 0.7, 0.97]),
        "learning_steps": rng.choice([[60, 600], [60, 600], [600], [], [60, 600, 3600], [30, 90], [86400]]),
        "relearning_steps": rng.choice([[600], [600], [], [60, 600], [1800]]),
        "maximum_interval": rng.choice([36500, 36500, 36500, 365, 30, 5]),
    }
    if rng.random() < 0.3:  # sometimes other parameters than the defaults, inside the allowed bounds
        config["parameters"] = [
            min(max(value * rng.uniform(0.7, 1.3), low), high)
            for value, low, high in zip(DEFAULTS, LOWER, UPPER)
        ]
    return config


def build_scheduler(config: dict) -> Scheduler:
    return Scheduler(
        parameters=config.get("parameters", DEFAULTS),
        desired_retention=config["desired_retention"],
        learning_steps=[timedelta(seconds=s) for s in config["learning_steps"]],
        relearning_steps=[timedelta(seconds=s) for s in config["relearning_steps"]],
        maximum_interval=config["maximum_interval"],
        enable_fuzzing=False,
    )


def next_review_time(rng: random.Random, card: Card) -> datetime:
    """On time, a little late, early (also on the same day) or days late. Never before the last review."""
    kind = rng.random()
    if kind < 0.10:
        return card.due
    if kind < 0.60:
        return card.due + timedelta(microseconds=rng.randrange(0, 2 * 3600 * 10**6))
    if kind < 0.80 and card.last_review is not None:
        span = max(1, (card.due - card.last_review) // MICROSECOND)
        return card.last_review + timedelta(microseconds=rng.randrange(0, span))
    return card.due + timedelta(days=rng.randrange(1, 40), microseconds=rng.randrange(0, 86400 * 10**6))


def make_sequence(rng: random.Random, card_id: int) -> dict:
    config = random_config(rng)
    length = rng.randint(4, 24)
    sequence: dict = {"config": config}
    schedulers = [build_scheduler(config)]
    switch_at = None
    if rng.random() < 0.12:  # change the settings in the middle, e.g. to fewer learning steps
        switch_at = rng.randint(1, length - 1)
        sequence["switch_at"] = switch_at
        sequence["config2"] = random_config(rng)
        schedulers.append(build_scheduler(sequence["config2"]))

    weights = RATING_STYLES[rng.choices(list(RATING_STYLES), weights=STYLE_WEIGHTS)[0]]
    start = datetime(2026, 1, 1, tzinfo=timezone.utc) + timedelta(microseconds=rng.randrange(0, 365 * 86400 * 10**6))
    card = Card(card_id=card_id, due=start)
    sequence["start_due"] = micros(start)

    reviews = []
    for index in range(length):
        scheduler = schedulers[1] if switch_at is not None and index >= switch_at else schedulers[0]
        rating = rng.choices(list(Rating), weights=weights)[0]
        review_time = next_review_time(rng, card)
        retrievability_before = float(scheduler.get_card_retrievability(card, review_time))
        card, _ = scheduler.review_card(card, rating, review_time)
        reviews.append([
            int(rating),
            micros(review_time),
            retrievability_before,
            int(card.state),
            -1 if card.step is None else card.step,
            card.stability,
            card.difficulty,
            micros(card.due),
        ])
    sequence["reviews"] = reviews
    return sequence


def make_rounding_sequences(first_card_id: int) -> list:
    """Intervals that land exactly on a half day, where the rounding rule decides the result.

    py-fsrs uses Python's round(), which sends exact halves to the even neighbour (2.5 -> 2, 8.5 -> 8).
    With these settings the first interval equals the initial stability: 0.5, 1.5, 2.5 and 8.5 days.
    """
    parameters = [0.5, 1.5, 2.5, 8.5] + list(DEFAULTS[4:])
    config = {
        "desired_retention": 0.9,
        "learning_steps": [],
        "relearning_steps": [],
        "maximum_interval": 36500,
        "parameters": parameters,
    }
    scheduler = build_scheduler(config)
    start = datetime(2026, 6, 1, 8, 0, tzinfo=timezone.utc)
    sequences = []
    for offset, first_rating in enumerate(Rating):
        card = Card(card_id=first_card_id + offset, due=start)
        reviews = []
        for rating in (first_rating, Rating.Good, Rating.Again, Rating.Good):
            review_time = card.due
            retrievability_before = float(scheduler.get_card_retrievability(card, review_time))
            card, _ = scheduler.review_card(card, rating, review_time)
            reviews.append([
                int(rating), micros(review_time), retrievability_before, int(card.state),
                -1 if card.step is None else card.step, card.stability, card.difficulty, micros(card.due),
            ])
        sequences.append({"config": config, "start_due": micros(start), "reviews": reviews})
    return sequences


def make_fuzz_table() -> list:
    """Fuzzed interval for fixed "random" values, read from py-fsrs itself."""
    intervals = list(range(1, 121)) + [150, 200, 365, 366, 500, 1000, 5000, 36499, 36500, 40000]
    rows = []
    original_random = fsrs_scheduler.random
    try:
        for maximum_interval in (36500, 365, 30, 5):
            scheduler = Scheduler(maximum_interval=maximum_interval, enable_fuzzing=True)
            for interval in intervals:
                for value in (0.0, 0.25, 0.5, 0.75, 0.999999999):
                    fsrs_scheduler.random = lambda value=value: value
                    fuzzed = scheduler._get_fuzzed_interval(interval=timedelta(days=interval))
                    rows.append([interval, maximum_interval, value, fuzzed.days])
    finally:
        fsrs_scheduler.random = original_random
    return rows


def main() -> None:
    rng = random.Random(SEED)
    data = {
        "generator": {
            "py_fsrs": importlib.metadata.version("fsrs"),
            "seed": SEED,
        },
        "default_parameters": list(DEFAULTS),
        "sequences": [make_sequence(rng, card_id) for card_id in range(1, SEQUENCES + 1)]
        + make_rounding_sequences(first_card_id=SEQUENCES + 1),
        "fuzz": make_fuzz_table(),
    }
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text(json.dumps(data, separators=(",", ":")) + "\n")
    review_count = sum(len(s["reviews"]) for s in data["sequences"])
    print(f"py-fsrs {data['generator']['py_fsrs']}: {len(data['sequences'])} sequences, "
          f"{review_count} reviews, {len(data['fuzz'])} fuzz rows -> {OUTPUT}")


if __name__ == "__main__":
    main()
