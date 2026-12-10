#!/usr/bin/env bash
# 连续 10 轮出口审计：证明「零外网 + 零原生错误提示」不是一次偶然
set -uo pipefail
PASS=0; FAIL=0
for i in $(seq 1 10); do
  OUT="data/demo/egress-run-$i.json"
  if node scripts/egress-live-audit.mjs --json "$OUT" > "/tmp/egress-run-$i.log" 2>&1; then
    PASS=$((PASS+1)); echo "run $i: PASS $(node -e "const j=require('./$OUT');console.log(JSON.stringify(j.totals))")"
  else
    FAIL=$((FAIL+1)); echo "run $i: FAIL $(node -e "try{const j=require('./$OUT');console.log(JSON.stringify(j.totals),JSON.stringify(j.toasts))}catch(e){console.log('no-json')}" 2>/dev/null)"
  fi
done
echo "TOTAL pass=$PASS fail=$FAIL"
