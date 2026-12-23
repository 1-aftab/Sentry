cd "$(dirname "$0")"
python3 mock.py > mock.log 2>&1 &
sleep 1
timeout 2400 python3 -u run.py > result.txt 2>&1; c=$?
cat result.txt; exit $c
