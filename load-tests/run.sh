#!/bin/bash
# The load test: 50 orders per second. Then it waits until all orders are confirmed and compares all systems.
#
#   load-tests/run.sh          2 minutes, 6,000 orders
#   load-tests/run.sh 10s      a short try, 500 orders
#
# The full system must run: docker compose --profile app up -d --build --wait
#
# Exit code: 0 = all rules are kept, and no order is lost or doubled
#            1 = something is wrong
set -uo pipefail
cd "$(dirname "$0")/.."

duration=${1:-2m}
LIMIT_SECONDS=900

give_up() {
  echo
  echo "The load test stops: $1"
  exit 1
}

sql() {
  docker compose exec -T postgres psql -U postgres -d orders -v ON_ERROR_STOP=1 -v since="${since:-}" -qAt <<<"$1"
}

# ---- 1. Prepare

# 50 clients register and log in from one address. That is exactly the limit for one address, so we start with 0.
sql "DELETE FROM request_limit" || give_up "PostgreSQL does not answer"
since=$(sql "SELECT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"')")

# ---- 2. Send the orders

echo "k6 sends 50 orders per second for $duration. The result comes at the end."
docker compose --profile app --profile load run --rm --no-deps -T -e DURATION="$duration" k6
k6_result=$?
end=$SECONDS

# ---- 3. Wait for the last order

printf 'Orders that are not confirmed yet:'
while true; do
  open=$(sql "SELECT count(*) FROM client_order WHERE created_at >= :'since' AND status IN ('RECEIVED', 'PROCESSING')") ||
    give_up "PostgreSQL does not answer"
  printf ' %s' "$open"
  [ "$open" != 0 ] || break
  ((SECONDS - end < LIMIT_SECONDS)) || give_up "this takes longer than $LIMIT_SECONDS seconds"
  sleep 2
done
echo
echo "The last order was confirmed $((SECONDS - end)) seconds after the end of the load."
echo

# ---- 4. Compare all systems

demo/compare.sh "$since" || give_up "the comparison is not good"
[ $k6_result -eq 0 ] || give_up "a rule of load-tests/orders.js is broken, see above"
echo
echo "All rules are kept."
