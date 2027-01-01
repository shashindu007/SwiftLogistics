#!/bin/bash
# Compares what the clients see with the orders in the CMS, the WMS and the ROS.
#
#   demo/compare.sh 2027-01-04T08:00:00Z
#
# It looks directly into the memory of the simulator, and not through integration-service. So a mistake in our
# adapters cannot hide itself. At the end, integration-service makes its own comparison through the adapters.
# The time must be later than the last start of the simulator, because the simulator forgets everything.
#
# Exit code: 0 = no differences
#            1 = there are differences
#            2 = we do not know: an order is not finished, or something does not answer
set -uo pipefail
cd "$(dirname "$0")/.."
# sort and comm must use the same order of letters.
export LC_ALL=C

since=${1:-}
lists=$(mktemp -d)
trap 'rm -rf "$lists"' EXIT
differences=0

give_up() {
  echo "We do not know: $1"
  exit 2
}

# sql <database> <query>
sql() {
  docker compose exec -T postgres psql -U postgres -d "$1" -v ON_ERROR_STOP=1 -v since="$since" -At -F ' ' <<<"$2"
}

# Reads order numbers and prints one line for each of them.
report() {
  while read -r order; do
    echo "DIFFERENCE: $order $1"
    differences=$((differences + 1))
  done
}

# ---- 1. Collect the lists. The orders come first: what is finished now is also finished later.

[ -n "$since" ] || give_up "please give a time, for example demo/compare.sh 2027-01-04T08:00:00Z"

# The last column is t when the event of the order left the outbox more than one minute ago, or when it has no event.
sql orders "
  SELECT CASE WHEN status = 'REJECTED' THEN 'rejected'
              WHEN status IN ('RECEIVED', 'PROCESSING') THEN 'open'
              ELSE 'confirmed' END,
         order_number,
         NOT EXISTS (SELECT FROM outbox WHERE order_id = client_order.id AND type = 'order.received'
                     AND (sent_at IS NULL OR sent_at > now() - interval '1 minute'))
  FROM client_order WHERE created_at >= :'since'" > "$lists/orders" || give_up "PostgreSQL did not accept the question"
[ -s "$lists/orders" ] || give_up "there are no orders since $since"

for kind in confirmed rejected open; do
  awk -v kind=$kind '$1 == kind { print $2 }' "$lists/orders" | sort > "$lists/$kind"
done
awk '$1 == "open" && $3 == "t" { print $2 }' "$lists/orders" | sort > "$lists/sent"

for system in CMS WMS ROS; do
  curl -sf "http://localhost:8082/simulator/orders/$system" > "$lists/json" || give_up "the simulator does not answer"
  # ["ORD-1","ORD-2"] becomes one order number in each line.
  tr -d '[]"' < "$lists/json" | tr ',' '\n' | sed '/^$/d' | sort > "$lists/$system"
done

# After the lists of the simulator. So an order that came in the meantime is not "unknown".
sql orders "SELECT order_number FROM client_order" | sort > "$lists/known" || give_up "PostgreSQL does not answer"

# First the queue, then the sagas. When the queue is empty, each of its orders already has a saga.
waiting=$(docker compose exec -T rabbitmq rabbitmqctl -q list_queues --no-table-headers name messages 2> /dev/null |
  awk '$1 == "integration.order-received" { print $2 }')
sql integration "SELECT order_number FROM saga" | sort > "$lists/saga" || give_up "PostgreSQL does not answer"

# ---- 2. Show the numbers.

echo "Orders since $since"
echo
printf '%-14s %8s %6s %6s %6s\n' '' orders CMS WMS ROS
for kind in confirmed rejected open; do
  printf '%-14s %8d' "${kind/open/not finished}" "$(wc -l < "$lists/$kind")"
  for system in CMS WMS ROS; do
    printf ' %6d' "$(comm -12 "$lists/$kind" <(uniq "$lists/$system") | wc -l)"
  done
  echo
done
echo

# ---- 3. Find the differences. "comm -23 a b" prints what is only in a, and "comm -12 a b" what is in both.

for system in CMS WMS ROS; do
  report "is confirmed, but the $system does not have it" < <(comm -23 "$lists/confirmed" "$lists/$system")
  report "is rejected, but it is still active in the $system" < <(comm -12 "$lists/rejected" "$lists/$system")
  report "is in the $system more than once" < <(uniq -d "$lists/$system")
  report "is active in the $system, but we do not know it" < <(comm -23 <(uniq "$lists/$system") "$lists/known")
done
# While the queue is not empty, or RabbitMQ does not answer, such an order is only "not finished".
if [ "$waiting" = 0 ]; then
  report "has no saga, so nobody works on it" < <(comm -23 "$lists/sent" "$lists/saga")
fi

# ---- 4. The comparison of integration-service.

answer=$(curl -sf --get --data-urlencode "since=$since" http://localhost:8081/actuator/comparison)
verdict=$(sed 's/.*"verdict":"\([A-Z_]*\)".*/\1/' <<<"$answer")
echo "integration-service says: ${verdict:-nothing, it does not answer}"
if [ "$verdict" != NO_DIFFERENCES ] && [ -n "$answer" ]; then
  echo "$answer"
fi

# ---- 5. The result.

if [ "$differences" -gt 0 ] || [ "$verdict" = DIFFERENCES ]; then
  echo "There are differences."
  exit 1
fi
[ ! -s "$lists/open" ] || give_up "orders that are not finished: $(wc -l < "$lists/open")"
[ "$verdict" = NO_DIFFERENCES ] || give_up "integration-service could not compare everything"
echo "No differences."
