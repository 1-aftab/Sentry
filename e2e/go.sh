#!/bin/bash
# Runs the whole test: the fake Gemini on the host, then the harness against the emulator.
set -u
cd "$(dirname "$0")"
mkdir -p result
python3 mock.py > mock.log 2>&1 &
timeout 3000 python3 -u run.py > result/result.txt 2>&1
code=$?
cat result/result.txt
exit $code
