# Additional client-side observations; imported after the original workload class.
import json
import os
import time
from collections import Counter, defaultdict
from pathlib import Path
from urllib.request import urlopen

import gevent
from locust import events

histograms = defaultdict(Counter)
errors = Counter()
process_samples = []
window = []


def sample_prometheus_process():
    url = os.environ.get("PROMETHEUS_URL", "http://127.0.0.1:9090").rstrip("/") + "/metrics"
    with urlopen(url, timeout=4) as response:
        lines = response.read().decode().splitlines()
    sample = {"time": time.time()}
    for metric in ("process_cpu_seconds_total", "process_resident_memory_bytes"):
        line = next(line for line in lines if line.startswith(metric + " "))
        sample[metric] = float(line.split()[1])
    process_samples.append(sample)


@events.test_start.add_listener
def observe_start(environment, **kwargs):
    if environment.parsed_options.num_users:
        start = time.time()
        window.extend([start + 90, start + 150])
        gevent.spawn_later(90, sample_prometheus_process)
        gevent.spawn_later(150, sample_prometheus_process)


@events.request.add_listener
def observed(name, response_time, exception, **kwargs):
    if window and window[0] <= time.time() < window[1]:
        histograms[name][round(response_time)] += 1
        errors[name] += int(exception is not None)


@events.quitting.add_listener
def save_window(environment, **kwargs):
    if histograms:
        path = Path("target/step5-results") / f"u{environment.parsed_options.num_users}_window.json"
        path.parent.mkdir(parents=True, exist_ok=True)
        result = {"window": window, "histograms": histograms, "errors": errors,
                  "process_samples": process_samples}
        path.write_text(json.dumps(result), encoding="utf-8")
