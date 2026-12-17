#!/usr/bin/env bash

BASE_URL="http://localhost:8080"
TODAY=$(date +%Y-%m-%d)
CHECK_IN_TIME="${TODAY}T12:00:00"
CHECK_OUT_TIME="${TODAY}T14:00:00"

echo "=== 1. Public Ping and Unauthenticated Access Denial (401) ==="
curl -i -X GET "${BASE_URL}/ping"
echo ""
curl -i -X GET "${BASE_URL}/api/clients"
echo ""

echo "=== 2. User Registration and Uniqueness Check ==="
curl -i -X POST "${BASE_URL}/api/auth/register" \
  -H "Content-Type: application/json" \
  -d '{"username":"ivan_user","password":"ivanPassword123"}'
echo ""

curl -i -X POST "${BASE_URL}/api/auth/register" \
  -H "Content-Type: application/json" \
  -d '{"username":"maria_user","password":"mariaPassword123"}'
echo ""

curl -i -X POST "${BASE_URL}/api/auth/register" \
  -H "Content-Type: application/json" \
  -d '{"username":"IVAN_USER","password":"duplicatePassword"}'
echo ""

echo "=== 3. Login and Current User Profile (/api/auth/login & /api/auth/me) ==="
IVAN_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"username":"ivan_user","password":"ivanPassword123"}')
echo "${IVAN_LOGIN}"
IVAN_TOKEN=$(echo "${IVAN_LOGIN}" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')

MARIA_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"username":"maria_user","password":"mariaPassword123"}')
MARIA_TOKEN=$(echo "${MARIA_LOGIN}" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')

ADMIN_LOGIN=$(curl -s -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123"}')
ADMIN_TOKEN=$(echo "${ADMIN_LOGIN}" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')

curl -i -X GET "${BASE_URL}/api/auth/me" \
  -H "Authorization: Bearer ${IVAN_TOKEN}"
echo ""

echo "=== 4. Create Owned Clients and Memberships Under Each User ==="
curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Authorization: Bearer ${IVAN_TOKEN}" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Ivan Ivanov","phone":"+79991112233","email":"ivan@example.com","birthDate":"1995-05-15","preferredLocker":"L-115"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Authorization: Bearer ${MARIA_TOKEN}" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Maria Petrova","phone":"+79992223344","email":"maria@example.com","birthDate":"1998-08-20","preferredLocker":"L-120"}'
echo ""

curl -i -X POST "${BASE_URL}/api/memberships" \
  -H "Authorization: Bearer ${IVAN_TOKEN}" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":1,\"type\":\"UNLIMITED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"price\":4500.00}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships" \
  -H "Authorization: Bearer ${MARIA_TOKEN}" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":2,\"type\":\"VISIT_BASED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"totalVisits\":5,\"price\":2500.00}"
echo ""

echo "=== 5. Resource Isolation and Forbidden Operations (403) ==="
curl -i -X GET "${BASE_URL}/api/clients" \
  -H "Authorization: Bearer ${IVAN_TOKEN}"
echo ""

curl -i -X GET "${BASE_URL}/api/clients/2" \
  -H "Authorization: Bearer ${IVAN_TOKEN}"
echo ""

curl -i -X PUT "${BASE_URL}/api/clients/2" \
  -H "Authorization: Bearer ${IVAN_TOKEN}" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Unauthorized Edit","phone":"+79992223344","email":"maria@example.com","birthDate":"1998-08-20"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients/2/block" \
  -H "Authorization: Bearer ${IVAN_TOKEN}"
echo ""

curl -i -X GET "${BASE_URL}/api/admin/users" \
  -H "Authorization: Bearer ${IVAN_TOKEN}"
echo ""

echo "=== 6. Check-in, Check-out, Freeze/Unfreeze, and Cross-User Membership Transfer ==="
curl -i -X POST "${BASE_URL}/api/memberships/1/check-in" \
  -H "Authorization: Bearer ${IVAN_TOKEN}" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/visits/1/check-out" \
  -H "Authorization: Bearer ${IVAN_TOKEN}" \
  -H "Content-Type: application/json" \
  -d "{\"exitTime\":\"${CHECK_OUT_TIME}\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/transfer?targetClientId=2" \
  -H "Authorization: Bearer ${IVAN_TOKEN}"
echo ""

curl -i -X GET "${BASE_URL}/api/memberships" \
  -H "Authorization: Bearer ${MARIA_TOKEN}"
echo ""

echo "=== 7. Administrator Operations (/api/admin & Club Management) ==="
curl -i -X GET "${BASE_URL}/api/admin/users" \
  -H "Authorization: Bearer ${ADMIN_TOKEN}"
echo ""

curl -i -X GET "${BASE_URL}/api/admin/stats" \
  -H "Authorization: Bearer ${ADMIN_TOKEN}"
echo ""

curl -i -X POST "${BASE_URL}/api/clients/2/block" \
  -H "Authorization: Bearer ${ADMIN_TOKEN}"
echo ""

curl -i -X POST "${BASE_URL}/api/clients/2/unblock" \
  -H "Authorization: Bearer ${ADMIN_TOKEN}"
echo ""

curl -i -X POST "${BASE_URL}/api/clients/seed?clients=10&membershipsPerClient=2" \
  -H "Authorization: Bearer ${ADMIN_TOKEN}"
echo ""
