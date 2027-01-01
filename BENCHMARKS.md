# Benchmarks

The runner is `benchmarks/run_benchmarks.py`. It prints only measurements from that run.

## Result from this environment

Command: `python3 benchmarks/run_benchmarks.py`

- `list_devices` succeeded in 39.6 ms
- Connected devices: none
- Task success rate, selector accuracy, recovery rate, median completion time, and P95 time: **not measured**

Do not treat the 39.6 ms figure as a device automation benchmark. It only times host device listing with no phone attached.

## How to test on hardware

```bash
python3 benchmarks/run_benchmarks.py
```

With a phone connected, the runner also times `device-info`. Full task benchmarks still need a dedicated device script and manual confirmation of each demo outcome.

Record:

- task success rate
- action success rate
- selector accuracy
- recovery success rate
- median and P95 completion time
- crash-free runs
- average retries

Only publish numbers from a real run.
