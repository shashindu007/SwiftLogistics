#!/bin/bash
# Shows that no order is lost: stops the WMS, sends 100 orders, starts the WMS and counts the packages.
#
#   demo/failure-demo.sh          the WMS comes back as soon as all orders wait for it
#   demo/failure-demo.sh 180      the WMS is down for at least 180 seconds, so the orders have the longest delay
#
# PostgreSQL, RabbitMQ and the three programs must run. When all of them run in Docker, only Caddy is open:
#
#   ORDER_SERVICE=https://localhost demo/failure-demo.sh
#
# Exit code: 0 = every order was accepted, each one has exactly one package, and demo/compare.sh has no difference
#            1 = something is wrong, or something does not answer
set -uo pipefail
cd "$(dirname "$0")/.."

ORDER_SERVICE=${ORDER_SERVICE:-http://localhost:8080}
INTEGRATION_SERVICE=${INTEGRATION_SERVICE:-http://localhost:8081}
SIMULATOR=${SIMULATOR:-http://localhost:8082}
ORDERS=100
# No part of the demo waits longer than this.
LIMIT_SECONDS=180

down_seconds=${1:-0}
run=$(date +%s)
email="demo-$run@swiftlogistics.test"
work=$(mktemp -d)

# ---- helpers

give_up() {
  echo
  echo "The demo stops: $1"
  exit 1
}

# turn <system> <mode>
turn() {
  curl -sf -o "$work/switches" -X PUT "$SIMULATOR/simulator/switches/$1/$2"
}

# Also after Ctrl+C or an error, the WMS must work again.
clean_up() {
  turn WMS NORMAL
  rm -rf "$work"
}
trap clean_up EXIT
trap 'exit 130' INT TERM

# Asks the database of order-service.
sql() {
  docker compose exec -T postgres psql -U postgres -d orders -v ON_ERROR_STOP=1 -v email="$email" -At <<<"$1"
}

# post <address> <json>. Prints the headers too, because the login answers with a cookie.
# -k: on this computer, Caddy makes its certificate itself, so curl does not know it.
post() {
  curl -ksf -i -H 'Content-Type: application/json' -d "$2" "$ORDER_SERVICE/api/v1$1"
}

# Each order has its own key. When the connection breaks, curl sends the same order again with the same key, like our
# website. So no order is there twice. The status of the answer and the answer itself go into two files.
submit() {
  curl -ksS --retry 3 --retry-all-errors -o "$work/answer-$1" -w '%{http_code}\n' "$ORDER_SERVICE/api/v1/orders" \
    -H "Cookie: $cookie" -H "Idempotency-Key: demo-$run-$1" -H 'Content-Type: application/json' \
    -d '{"product": "Tea set", "quantity": 2, "weightGrams": 1200, "recipientName": "Nimal Perera",
         "address": "12 Galle Road, Colombo 03", "latitude": 6.9101, "longitude": 79.8508, "priority": "NORMAL"}' \
    > "$work/status-$1"
}

waiting_orders() {
  sql "SELECT count(*) FROM order_step JOIN client_order ON client_order.id = order_id
       JOIN app_user ON app_user.id = owner_id
       WHERE email = :'email' AND step = 'WMS' AND order_step.status = 'WAITING'"
}

confirmed_orders() {
  sql "SELECT count(*) FROM client_order JOIN app_user ON app_user.id = owner_id
       WHERE email = :'email' AND status IN ('CONFIRMED', 'READY')"
}

# wait_for_all <text> <command>. Asks every second until the answer is 100, and prints each new number.
wait_for_all() {
  local start=$SECONDS last='' count
  printf '%s:' "$1"
  while true; do
    count=$("$2") || give_up "PostgreSQL does not answer"
    [ "$count" = "$last" ] || printf ' %s' "$count"
    [ "$count" != "$ORDERS" ] || break
    ((SECONDS - start < LIMIT_SECONDS)) || give_up "this takes longer than $LIMIT_SECONDS seconds"
    last=$count
    sleep 1
  done
  echo
}

# Only the packages of this demo. An order with two packages counts twice, so 100 means: none is lost or doubled.
packages() {
  curl -sf "$SIMULATOR/simulator/orders/WMS" > "$work/wms" || return 1
  # ["ORD-1","ORD-2"] becomes one order number in each line.
  tr -d '[]"' < "$work/wms" | tr ',' '\n' | grep -cxFf "$work/numbers"
}

# ---- 1. Is everything ready?

[[ $down_seconds =~ ^[0-9]+$ ]] || give_up "the time must be a number of seconds, for example 180"
for system in CMS WMS ROS; do
  turn $system NORMAL || give_up "legacy-simulator does not answer"
done
curl -sf -o "$work/health" "$INTEGRATION_SERVICE/actuator/health" || give_up "integration-service is not ready"
# From the clock of PostgreSQL, because it also writes the time of each order.
since=$(sql "SELECT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"')") ||
  give_up "PostgreSQL does not answer"

# ---- 2. A new client

password=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')
post /auth/register "{\"email\": \"$email\", \"name\": \"Demo Client\", \"password\": \"$password\"}" > "$work/client" ||
  give_up "order-service does not answer"
# The cookie is only for HTTPS, so curl would not send it back over HTTP. We do it by hand.
cookie=$(post /auth/login "{\"email\": \"$email\", \"password\": \"$password\"}" |
  tr -d '\r' | sed -n 's/^[Ss]et-[Cc]ookie: \(session=[^;]*\).*/\1/p')
[ -n "$cookie" ] || give_up "the login failed"

# ---- 3. Break the WMS and send the orders, 10 at the same time

turn WMS DOWN || give_up "legacy-simulator does not answer"
down_since=$SECONDS
echo "The WMS is down."

for ((i = 1; i <= ORDERS; i++)); do
  submit "$i" &
  ((i % 10)) || wait
done
wait
accepted=$(cat "$work"/status-* | grep -c '^202$')
echo "$ORDERS orders sent: $accepted accepted, $((ORDERS - accepted)) refused."
if [ "$accepted" -ne "$ORDERS" ]; then
  echo "How often, and which status (000 = no answer):"
  grep -hv '^202$' "$work"/status-* | sort | uniq -c
  give_up "every order must be accepted"
fi
grep -oh '"orderNumber":"[^"]*"' "$work"/answer-* | cut -d '"' -f 4 > "$work/numbers"

wait_for_all "Orders that wait for the WMS" waiting_orders
echo "Packages: $(packages)."

rest=$((down_seconds - (SECONDS - down_since)))
if ((rest > 0)); then
  echo "The WMS stays down for $rest more seconds."
  sleep "$rest"
fi

# ---- 4. Repair the WMS and watch

turn WMS NORMAL || give_up "legacy-simulator does not answer"
up_since=$SECONDS
echo "The WMS works again after $((up_since - down_since)) seconds."

wait_for_all "Confirmed orders" confirmed_orders
echo "The last order was confirmed $((SECONDS - up_since)) seconds after the WMS came back."

# ---- 5. Count

packages=$(packages)
echo "Packages: $packages."
[ "$packages" -eq "$ORDERS" ] || give_up "there must be exactly $ORDERS packages"
echo
demo/compare.sh "$since" || give_up "the comparison is not good"
echo
echo "No order is lost, and no order is there twice."
