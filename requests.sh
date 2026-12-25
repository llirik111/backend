#!/usr/bin/env bash

BASE_URL="http://localhost:8080"
TODAY=$(date +%Y-%m-%d)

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
curl -i -X POST "${BASE_URL}/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{"username":"ivan_user","password":"ivanPassword123"}'
echo ""

curl -i -u ivan_user:ivanPassword123 -X GET "${BASE_URL}/api/auth/me"
echo ""

echo "=== 4. Create Owned Clients and Tariff-Priced Memberships Under Each User ==="
curl -i -u ivan_user:ivanPassword123 -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Ivan Ivanov","phone":"+79991112233","email":"ivan@example.com","birthDate":"1995-05-15","preferredLocker":"L-115"}'
echo ""

curl -i -u maria_user:mariaPassword123 -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Maria Petrova","phone":"+79992223344","email":"maria@example.com","birthDate":"1998-08-20","preferredLocker":"L-120"}'
echo ""

curl -i -u ivan_user:ivanPassword123 -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":1,\"type\":\"UNLIMITED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"price\":0}"
echo ""

curl -i -u ivan_user:ivanPassword123 -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":1,\"type\":\"UNLIMITED\",\"startDate\":\"${TODAY}\",\"durationDays\":30}"
echo ""

curl -i -u maria_user:mariaPassword123 -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":2,\"type\":\"VISIT_BASED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"totalVisits\":5}"
echo ""

echo "=== 5. Resource Isolation and Forbidden Operations (403) ==="
curl -i -u ivan_user:ivanPassword123 -X GET "${BASE_URL}/api/clients"
echo ""

curl -i -u ivan_user:ivanPassword123 -X GET "${BASE_URL}/api/clients/2"
echo ""

curl -i -u ivan_user:ivanPassword123 -X PUT "${BASE_URL}/api/clients/2" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Unauthorized Edit","phone":"+79992223344","email":"maria@example.com","birthDate":"1998-08-20"}'
echo ""

curl -i -u ivan_user:ivanPassword123 -X POST "${BASE_URL}/api/clients/2/block"
echo ""

curl -i -u ivan_user:ivanPassword123 -X GET "${BASE_URL}/api/admin/users"
echo ""

echo "=== 6. Check-in, Check-out, and Cross-User Membership Transfer ==="
curl -i -u ivan_user:ivanPassword123 -X POST "${BASE_URL}/api/memberships/1/check-in" \
  -H "Content-Type: application/json" \
  -d '{}'
echo ""

curl -i -u ivan_user:ivanPassword123 -X POST "${BASE_URL}/api/visits/1/check-out"
echo ""

curl -i -u ivan_user:ivanPassword123 -X POST "${BASE_URL}/api/memberships/1/transfer?targetClientId=2"
echo ""

curl -i -u maria_user:mariaPassword123 -X GET "${BASE_URL}/api/memberships"
echo ""

echo "=== 7. Administrator Operations (/api/admin & Club Management) ==="
curl -i -u admin:admin123 -X GET "${BASE_URL}/api/admin/users"
echo ""

curl -i -u admin:admin123 -X GET "${BASE_URL}/api/admin/stats"
echo ""

curl -i -u admin:admin123 -X POST "${BASE_URL}/api/clients/2/block"
echo ""

curl -i -u admin:admin123 -X POST "${BASE_URL}/api/clients/2/unblock"
echo ""

curl -i -u admin:admin123 -X POST "${BASE_URL}/api/clients/seed?clients=10&membershipsPerClient=2"
echo ""
