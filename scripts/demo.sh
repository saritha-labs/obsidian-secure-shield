#!/usr/bin/env bash
# Guided walkthrough of every runnable security layer.
# Start the app first: ./gradlew bootRun
set -u

BASE="${BASE:-http://localhost:8080}"
API_KEY="${API_KEY:-svc_2d4ba4ff9593463214d7d57e22bfe3a5}"
PASSWORD="DemoPass!2026"

json() { python3 -c "import sys,json; d=json.load(sys.stdin); print(d$1)"; }
code() { curl -s -o /dev/null -w '%{http_code}' "$@"; }
head_line() { printf '\n\033[1m== %s ==\033[0m\n' "$1"; }

head_line "1. Health endpoint is public, other Actuator endpoints are not"
echo "health: $(curl -s "$BASE/actuator/health")"
echo "env (anonymous): $(code "$BASE/actuator/env")"
echo "env (HTTP Basic admin): $(code -u "admin:$PASSWORD" "$BASE/actuator/env") (404 = not exposed)"

head_line "2. No token -> 401, with correlation id"
curl -s -D /tmp/shield_headers "$BASE/api/v1/members/me" > /dev/null
echo "status: $(awk 'NR==1{print $2}' /tmp/shield_headers)"
grep -iE '^(x-correlation-id|x-content-type-options|x-frame-options|content-security-policy)' /tmp/shield_headers

head_line "3. Login (JWT access + refresh) and PII masking"
LOGIN=$(curl -s -X POST "$BASE/api/v1/auth/login" -H 'Content-Type: application/json' \
  -d "{\"username\":\"alice\",\"password\":\"$PASSWORD\"}")
TOKEN=$(echo "$LOGIN" | json "['accessToken']")
echo "token type: $(echo "$LOGIN" | json "['tokenType']"), expires in: $(echo "$LOGIN" | json "['expiresInSeconds']")s"
curl -s "$BASE/api/v1/members/me" -H "Authorization: Bearer $TOKEN" | python3 -m json.tool

head_line "4. Object ownership (BOLA): alice cannot read another member"
echo "GET /members/librarian as alice: $(code "$BASE/api/v1/members/librarian" -H "Authorization: Bearer $TOKEN") (403)"

head_line "5. Staff list, suspended member removed by @PostFilter"
LIB_TOKEN=$(curl -s -X POST "$BASE/api/v1/auth/login" -H 'Content-Type: application/json' \
  -d "{\"username\":\"librarian\",\"password\":\"$PASSWORD\"}" | json "['accessToken']")
curl -s "$BASE/api/v1/members" -H "Authorization: Bearer $LIB_TOKEN" \
  | python3 -c "import sys,json; print([m['username'] for m in json.load(sys.stdin)])"

head_line "6. API key for service-to-service calls (JWT is not enough)"
echo "API key: $(code "$BASE/api/v1/service/ping" -H "X-API-Key: $API_KEY")"
echo "member JWT: $(code "$BASE/api/v1/service/ping" -H "Authorization: Bearer $TOKEN") (403)"

head_line "7. Idempotency key stops a duplicate payment"
PAY="{\"amount\":1.00,\"currency\":\"USD\"}"
echo "first:  $(code -X POST "$BASE/api/v1/members/alice/fines/payments" -H "Authorization: Bearer $LIB_TOKEN" \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-pay-1' -d "$PAY")"
echo "retry:  $(code -X POST "$BASE/api/v1/members/alice/fines/payments" -H "Authorization: Bearer $LIB_TOKEN" \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-pay-1' -d "$PAY") (409)"

head_line "8. GDPR subject access export (unmasked, owner only)"
curl -s "$BASE/api/v1/compliance/me/export" -H "Authorization: Bearer $TOKEN" \
  | python3 -c "import sys,json; d=json.load(sys.stdin); print({'username':d['username'],'governmentIdNumber':d['governmentIdNumber'],'consents':[d['marketingConsent'],d['analyticsConsent']]})"

head_line "9. Security headers and API deprecation on a v1 route"
curl -s -D - -o /dev/null "$BASE/api/v1/members/me" -H "Authorization: Bearer $TOKEN" \
  | grep -iE '^(x-ratelimit-remaining|deprecation|sunset|x-api-version)'

head_line "10. Audit trail (ADMIN)"
ADMIN_TOKEN=$(curl -s -X POST "$BASE/api/v1/auth/login" -H 'Content-Type: application/json' \
  -d "{\"username\":\"admin\",\"password\":\"$PASSWORD\"}" | json "['accessToken']")
curl -s "$BASE/api/v1/admin/audit?limit=4" -H "Authorization: Bearer $ADMIN_TOKEN" | python3 -m json.tool

head_line "11. Rate limit (token bucket) - 70 fast calls"
LAST=0
for i in $(seq 1 70); do
  LAST=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/members/me" -H "Authorization: Bearer $TOKEN")
done
echo "last status: $LAST (429 once the bucket is empty)"

head_line "Done"
echo "Other flows to try: MFA enroll/activate, session login + CSRF, erasure, checkout."
echo "See README.md and docs/SECURITY-MATRIX.md."
