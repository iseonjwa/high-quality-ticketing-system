#!/usr/bin/env bash
# 두 변형을 번갈아 3회씩 잰다(같은 호스트의 다른 부하가 한쪽에만 몰리지 않게).
set -euo pipefail
cd "$(dirname "$0")"
for r in 1 2 3; do
  ./round.sh none "none-$r"
  ./round.sh redisson "lock-$r"
done
echo ALL_DONE
