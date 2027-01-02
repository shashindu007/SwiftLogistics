// Sends 50 orders per second through Caddy, like 50 busy shops. load-tests/run.sh starts it.
import { check } from 'k6'
import exec from 'k6/execution'
import http from 'k6/http'

const API = 'https://localhost/api/v1'
const CLIENTS = 50
const JSON_TYPE = { 'Content-Type': 'application/json' }

export const options = {
  // On this computer, Caddy makes its certificate itself, so k6 does not know it.
  insecureSkipTLSVerify: true,
  scenarios: {
    orders: {
      // 50 new orders start in each second, also when the answers are slow. Real clients do not wait for each other.
      executor: 'constant-arrival-rate',
      rate: 50,
      timeUnit: '1s',
      duration: __ENV.DURATION || '2m',
      preAllocatedVUs: 50,
      maxVUs: 200,
    },
  },
  // When one of these rules is broken, k6 ends with an error.
  thresholds: {
    'http_req_duration{name:order}': ['p(95)<300'],
    checks: ['rate==1'],
    // Orders that k6 could not send in time.
    dropped_iterations: ['count==0'],
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
}

/** Runs once before the test. Returns the login cookie of each client. */
export function setup() {
  const run = Date.now()
  const cookies = []
  for (let i = 0; i < CLIENTS; i++) {
    const account = { email: `load-${run}-${i}@swiftlogistics.test`, name: `Shop ${i}`, password: `load-test-${run}` }
    post('/auth/register', account, JSON_TYPE)
    const login = post('/auth/login', account, JSON_TYPE)
    if (login.status !== 200) {
      exec.test.abort(`The login of client ${i} gave ${login.status}: ${login.body}`)
    }
    cookies.push('session=' + login.cookies.session[0].value)
  }
  return cookies
}

/** One order. The clients take turns, so each one sends one order per second. */
export default function (cookies) {
  const number = exec.scenario.iterationInTest
  const response = post('/orders', {
    product: 'Tea set',
    quantity: 2,
    weightGrams: 1200,
    recipientName: 'Nimal Perera',
    address: `${number} Galle Road, Colombo 03`,
    latitude: 6.9101,
    longitude: 79.8508,
    priority: 'NORMAL',
  }, { ...JSON_TYPE, Cookie: cookies[number % CLIENTS], 'Idempotency-Key': `load-${number}` }, 'order')

  if (!check(response, { 'the order is accepted': (answer) => answer.status === 202 })) {
    console.error(`Order ${number} gave ${response.status}: ${response.error || response.body}`)
  }
}

function post(path, body, headers, name = path) {
  return http.post(API + path, JSON.stringify(body), { headers, tags: { name } })
}
