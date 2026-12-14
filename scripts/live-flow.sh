#!/usr/bin/env bash
set -u
BASE="${1:-http://localhost:8080}"
OUT="${2:-docs/evidence/payment-flow.txt}"
mkdir -p "$(dirname "$OUT")"
: > "$OUT"
exec > >(tee "$OUT") 2>&1
hr() { echo; echo "===== $1 ====="; }

hr "1. Login as alice (MEMBER)"
ALICE=$(curl -s -H 'Content-Type: application/json' -d '{"username":"alice","password":"DemoPass!2026"}' "$BASE/api/v1/auth/login")
echo "$ALICE" | python3 -m json.tool
ALICE_TOKEN=$(printf '%s' "$ALICE" | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')

hr "2. Login as admin (ADMIN, for the refund step)"
ADMIN=$(curl -s -H 'Content-Type: application/json' -d '{"username":"admin","password":"DemoPass!2026"}' "$BASE/api/v1/auth/login")
echo "$ADMIN" | python3 -m json.tool
ADMIN_TOKEN=$(printf '%s' "$ADMIN" | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')

hr "3. Tokenize a card: a provider token only, never a PAN"
TOKENIZE=$(curl -s -H "Authorization: Bearer $ALICE_TOKEN" -H 'Content-Type: application/json' \
  -d '{"providerToken":"tok_visa_4242","brand":"Visa","last4":"4242","expMonth":12,"expYear":2027}' \
  "$BASE/api/v1/payments/methods")
echo "$TOKENIZE" | python3 -m json.tool
PM_ID=$(printf '%s' "$TOKENIZE" | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')

hr "4. Charge 4.00 USD (above the SCA threshold of 1.00) -> REQUIRES_ACTION"
CHARGE=$(curl -s -H "Authorization: Bearer $ALICE_TOKEN" -H 'Idempotency-Key: pay-demo-1' -H 'Content-Type: application/json' \
  -d "{\"amount\":4.00,\"currency\":\"USD\",\"paymentMethodId\":\"$PM_ID\",\"description\":\"demo charge\"}" \
  "$BASE/api/v1/payments")
echo "$CHARGE" | python3 -m json.tool
PAY_ID=$(printf '%s' "$CHARGE" | python3 -c 'import sys,json; print(json.load(sys.stdin)["transactionId"])')

hr "5. Idempotent replay with the same key -> same payment, no second charge"
REPLAY=$(curl -s -H "Authorization: Bearer $ALICE_TOKEN" -H 'Idempotency-Key: pay-demo-1' -H 'Content-Type: application/json' \
  -d "{\"amount\":4.00,\"currency\":\"USD\",\"paymentMethodId\":\"$PM_ID\",\"description\":\"demo charge\"}" \
  "$BASE/api/v1/payments")
echo "$REPLAY" | python3 -m json.tool

hr "6. Complete the 3-D Secure challenge -> CAPTURED"
CONFIRM=$(curl -s -X POST -H "Authorization: Bearer $ALICE_TOKEN" \
  "$BASE/api/v1/payments/$PAY_ID/confirm?challengeToken=challenge-ok")
echo "$CONFIRM" | python3 -m json.tool

hr "7. Refund by admin (capped at the captured amount)"
REFUND=$(curl -s -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"amount":4.00,"currency":"USD","reason":"demo refund"}' \
  "$BASE/api/v1/payments/$PAY_ID/refunds")
echo "$REFUND" | python3 -m json.tool

hr "8. Card data in the body is rejected (CardDataGuard)"
CARDDATA=$(curl -s -H "Authorization: Bearer $ALICE_TOKEN" -H 'Content-Type: application/json' \
  -d '{"providerToken":"4111111111111111","brand":"Visa","last4":"1111","expMonth":12,"expYear":2027}' \
  "$BASE/api/v1/payments/methods")
echo "$CARDDATA" | python3 -m json.tool

echo
echo "Flow complete."