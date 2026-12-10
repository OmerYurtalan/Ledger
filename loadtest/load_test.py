#!/usr/bin/env python3
"""
Load test for the transfer endpoint, standard library only (Python 3.9+).

Creates N funded accounts, fires random transfers between them from many threads at once
(including opposite directions on the same pair, the classic deadlock scenario), then checks
that no money was created or lost and prints latency percentiles.

    python3 loadtest/load_test.py --url http://localhost:8080 --key dev-secret-key \
        --accounts 20 --threads 32 --requests 5000

Run it with the rate limit raised (RATE_LIMIT_PER_SECOND / RATE_LIMIT_CAPACITY), otherwise
most requests are answered with 429 by design.
"""
import argparse
import json
import random
import statistics
import threading
import time
import urllib.error
import urllib.request
import uuid
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal


def call(base, key, method, path, body=None, headers=None):
    req = urllib.request.Request(base + path, method=method,
                                 data=json.dumps(body).encode() if body is not None else None)
    req.add_header("X-API-Key", key)
    req.add_header("Content-Type", "application/json")
    for name, value in (headers or {}).items():
        req.add_header(name, value)
    try:
        with urllib.request.urlopen(req, timeout=30) as res:
            return res.status, json.loads(res.read() or b"null")
    except urllib.error.HTTPError as err:
        return err.code, json.loads(err.read() or b"null")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--url", default="http://localhost:8080")
    p.add_argument("--key", default="dev-secret-key", help="administrator API key")
    p.add_argument("--accounts", type=int, default=20)
    p.add_argument("--threads", type=int, default=32)
    p.add_argument("--requests", type=int, default=5000)
    p.add_argument("--initial", default="10000.00", help="starting balance of every account")
    a = p.parse_args()

    run_id = uuid.uuid4().hex[:8]
    status, customer = call(a.url, a.key, "POST", "/api/v1/customers",
                            {"fullName": "Load Test", "email": f"load-{run_id}@example.com"})
    assert status == 201, (status, customer)
    ids = []
    for _ in range(a.accounts):
        status, account = call(a.url, a.key, "POST", f"/api/v1/customers/{customer['id']}/accounts", {"currency": "TRY"})
        assert status == 201, (status, account)
        call(a.url, a.key, "POST", "/api/v1/transactions/deposits", {"accountId": account["id"], "amount": a.initial})
        ids.append(account["id"])

    latencies, codes, lock = [], Counter(), threading.Lock()

    def one_transfer(_):
        source, target = random.sample(ids, 2)
        body = {"sourceAccountId": source, "targetAccountId": target, "amount": random.randint(1, 500)}
        start = time.perf_counter()
        status, _ = call(a.url, a.key, "POST", "/api/v1/transactions/transfers", body,
                         {"Idempotency-Key": str(uuid.uuid4())})
        elapsed = (time.perf_counter() - start) * 1000
        with lock:
            latencies.append(elapsed)
            codes[status] += 1

    started = time.perf_counter()
    with ThreadPoolExecutor(max_workers=a.threads) as pool:
        list(pool.map(one_transfer, range(a.requests)))
    duration = time.perf_counter() - started

    total = sum(Decimal(str(call(a.url, a.key, "GET", f"/api/v1/accounts/{i}/balance")[1]["balance"])) for i in ids)
    expected = Decimal(a.initial) * len(ids)
    q = statistics.quantiles(latencies, n=100)

    print(f"requests      {a.requests} in {duration:.1f}s  ->  {a.requests / duration:.0f} req/s with {a.threads} threads")
    print(f"status codes  {dict(sorted(codes.items()))}   (201 = done, 422 = insufficient funds, 409 = busy, 429 = rate limited)")
    print(f"latency ms    p50 {q[49]:.1f}   p95 {q[94]:.1f}   p99 {q[98]:.1f}   max {max(latencies):.1f}")
    print(f"money check   sum of balances {total} / expected {expected}  ->  {'OK' if total == expected else 'MISMATCH'}")
    if total != expected or any(code >= 500 for code in codes):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
