#!/usr/bin/env bash

BASE_URL="http://localhost:8080"
TODAY=$(date +%Y-%m-%d)
CHECK_IN_TIME="${TODAY}T12:00:00"
CHECK_OUT_TIME="${TODAY}T14:00:00"
BAD_CHECK_OUT_TIME="${TODAY}T14:15:00"

echo "=== 1. Ping endpoint tests ==="
curl -i -X GET "${BASE_URL}/ping"
echo ""
curl -i -X POST "${BASE_URL}/ping"
echo ""

echo "=== 2. Create clients (POST /api/clients) ==="
curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Ivan Ivanov","phone":"+79991112233","email":"ivan@example.com","birthDate":"1995-05-15","preferredLocker":"L-115"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Maria Petrova","phone":"+79992223344","email":"maria@example.com","birthDate":"1998-08-20","preferredLocker":"L-120"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Alexey Sidorov","phone":"+79993334455","email":"alex@example.com","birthDate":"2000-01-10"}'
echo ""

echo "=== 3. Validation and Conflict errors on client creation ==="
curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"","phone":"+79990000000","email":"empty@example.com","birthDate":"1990-01-01"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Invalid Email","phone":"+79990000001","email":"not-an-email","birthDate":"1990-01-01"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Invalid Locker","phone":"+79990000002","email":"locker_err@example.com","birthDate":"1990-01-01","preferredLocker":"L-0101"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Duplicate Phone","phone":"+79991112233","email":"other@example.com","birthDate":"1990-01-01"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Duplicate Email Case","phone":"+79990000003","email":"IVAN@EXAMPLE.COM","birthDate":"1990-01-01"}'
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d 'null'
echo ""

echo "=== 4. Get and filter clients (GET /api/clients) ==="
curl -i -X GET "${BASE_URL}/api/clients"
echo ""

curl -i -X GET "${BASE_URL}/api/clients?query=Petrova"
echo ""

curl -i -X GET "${BASE_URL}/api/clients/1"
echo ""

curl -i -X GET "${BASE_URL}/api/clients/999"
echo ""

curl -i -X GET "${BASE_URL}/api/clients/abc"
echo ""

echo "=== 5. Update, block, unblock and delete client ==="
curl -i -X PUT "${BASE_URL}/api/clients/1" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Ivan Ivanov Updated","phone":"+79991112233","email":"ivan_new@example.com","birthDate":"1995-05-15","preferredLocker":"L-116"}'
echo ""

curl -i -X PUT "${BASE_URL}/api/clients/1" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Should Not Change","phone":"+79991112233","email":"bad-email","birthDate":"1995-05-15"}'
echo ""

curl -i -X GET "${BASE_URL}/api/clients/1"
echo ""

curl -i -X POST "${BASE_URL}/api/clients/3/block"
echo ""

curl -i -X POST "${BASE_URL}/api/clients/3/unblock"
echo ""

curl -i -X DELETE "${BASE_URL}/api/clients/3"
echo ""

curl -i -X GET "${BASE_URL}/api/clients/3"
echo ""

echo "=== 6. Create memberships (POST /api/memberships) ==="
curl -i -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":1,\"type\":\"UNLIMITED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"price\":4500.00}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":2,\"type\":\"VISIT_BASED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"totalVisits\":1,\"price\":1200.00}"
echo ""

echo "=== 7. Membership validation errors and foreign key non-existent client check ==="
curl -i -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":2,\"type\":\"VISIT_BASED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"price\":1000.00}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":999999,\"type\":\"UNLIMITED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"price\":1000.00}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships" \
  -H "Content-Type: application/json" \
  -d "{\"clientId\":1,\"type\":\"UNLIMITED\",\"startDate\":\"${TODAY}\",\"durationDays\":30,\"price\":-500.00}"
echo ""

curl -i -X PUT "${BASE_URL}/api/memberships/1" \
  -H "Content-Type: application/json" \
  -d '{"endDate":"2027-12-31","price":-200.00}'
echo ""

curl -i -X PUT "${BASE_URL}/api/memberships/1" \
  -H "Content-Type: application/json" \
  -d '{"endDate":"2027-12-15","price":5200.00}'
echo ""

echo "=== 8. Get and filter memberships (GET /api/memberships) ==="
curl -i -X GET "${BASE_URL}/api/memberships"
echo ""

curl -i -X GET "${BASE_URL}/api/memberships?clientId=1"
echo ""

curl -i -X GET "${BASE_URL}/api/memberships?type=VISIT_BASED"
echo ""

echo "=== 9. Freeze, frozen-client deletion guard, and Unfreeze ==="
curl -i -X POST "${BASE_URL}/api/memberships/1/freeze" \
  -H "Content-Type: application/json" \
  -d "{\"days\":10,\"requestDate\":\"${TODAY}\"}"
echo ""

curl -i -X DELETE "${BASE_URL}/api/clients/1"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/freeze" \
  -H "Content-Type: application/json" \
  -d "{\"days\":5,\"requestDate\":\"${TODAY}\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/2/freeze" \
  -H "Content-Type: application/json" \
  -d "{\"days\":7,\"requestDate\":\"${TODAY}\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/check-in" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\",\"preferredLocker\":\"L-105\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/unfreeze" \
  -H "Content-Type: application/json" \
  -d "{\"requestDate\":\"${TODAY}\"}"
echo ""

echo "=== 10. Multi-object Check-in, Atomic Rollback on conflict, and Locker Validation ==="
curl -i -X POST "${BASE_URL}/api/memberships/1/check-in" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\",\"preferredLocker\":\"L-999\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/check-in" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\",\"preferredLocker\":\"L-0101\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/check-in" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\",\"preferredLocker\":\"L-101\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/2/check-in" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\",\"preferredLocker\":\"L-101\"}"
echo ""

curl -i -X GET "${BASE_URL}/api/memberships/2"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/2/check-in" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\"}"
echo ""

curl -i -X GET "${BASE_URL}/api/memberships/2"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/2/check-in" \
  -H "Content-Type: application/json" \
  -d "{\"visitTime\":\"${CHECK_IN_TIME}\"}"
echo ""

echo "=== 11. Visits listing, Check-out, and Visit History preservation ==="
curl -i -X GET "${BASE_URL}/api/visits?status=IN_PROGRESS"
echo ""

curl -i -X GET "${BASE_URL}/api/visits/1"
echo ""

curl -i -X POST "${BASE_URL}/api/visits/1/check-out" \
  -H "Content-Type: application/json" \
  -d "{\"exitTime\":\"${CHECK_OUT_TIME}\"}"
echo ""

curl -i -X POST "${BASE_URL}/api/visits/1/check-out" \
  -H "Content-Type: application/json" \
  -d "{\"exitTime\":\"${BAD_CHECK_OUT_TIME}\"}"
echo ""

curl -i -X DELETE "${BASE_URL}/api/memberships/1"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/cancel"
echo ""

curl -i -X DELETE "${BASE_URL}/api/memberships/1"
echo ""

echo "=== 12. Bulk seeding and N+1 prevention test ==="
curl -i -X POST "${BASE_URL}/api/clients/seed?clients=50&membershipsPerClient=2"
echo ""

curl -i -X GET "${BASE_URL}/api/clients/with-memberships"
echo ""

echo "=== 13. HTTP error handling and resilience ==="
curl -i -X PUT "${BASE_URL}/ping"
echo ""

curl -i -X POST "${BASE_URL}/api/memberships/1/transfer"
echo ""

curl -i -X POST "${BASE_URL}/api/clients" \
  -H "Content-Type: application/json" \
  -d '{"fullName": "Broken Json'
echo ""

curl -i -X GET "${BASE_URL}/api/non-existent-route"
echo ""
