# OrderFlow — Distributed Order Processing System

A production-grade microservices project built with **Spring Boot**, **Apache Kafka**, **PostgreSQL**, **Redis**, and **JWT Authentication**. Implements the **Choreography-based Saga Pattern** for distributed transaction management across 4 independent services.

---

## Table of Contents

- [Architecture Overview](#architecture-overview)
- [Tech Stack](#tech-stack)
- [Services](#services)
- [How the Saga Pattern Works](#how-the-saga-pattern-works)
- [Prerequisites](#prerequisites)
- [Installation & Setup](#installation--setup)
- [Running the Project](#running-the-project)
- [API Documentation](#api-documentation)
- [Testing the Flow](#testing-the-flow)
- [Project Structure](#project-structure)
- [Key Concepts](#key-concepts)

---

## Architecture Overview

```
[Client / Postman]
        │
        ▼
[API Gateway :8080]  ← JWT validation, request routing
        │
   ┌────┴─────────────────┐
   ▼                       ▼
[Auth Service :8084]   [Order Service :8081]
[authdb - Postgres]    [orderdb - Postgres]
[Redis - tokens]       [Redis - idempotency]
                            │
                        [Kafka]
                            │
              ┌─────────────┴─────────────┐
              ▼                           ▼
   [Inventory Service :8082]   [Payment Service :8083]
   [inventorydb - Postgres]    [paymentdb - Postgres]
```

All inter-service communication happens **exclusively through Kafka events** — services never call each other via HTTP. This ensures loose coupling and resilience.

---

## Tech Stack

| Technology | Purpose |
|---|---|
| **Spring Boot 3.2** | Core framework for all microservices |
| **Spring Cloud Gateway** | API Gateway — single entry point, JWT validation |
| **Apache Kafka** | Async event bus between services |
| **PostgreSQL** | Persistent storage — one database per service |
| **Redis** | JWT refresh token storage + idempotency keys |
| **Spring Security + JWT** | Authentication and authorization |
| **BCrypt** | Password hashing (12 rounds) |
| **Lombok** | Boilerplate reduction |
| **Swagger / OpenAPI 3** | API documentation |

---

## Services

| Service | Port | Responsibility |
|---|---|---|
| **API Gateway** | 8080 | Routes all requests, validates JWT tokens |
| **Auth Service** | 8084 | Register, login, token refresh, logout |
| **Order Service** | 8081 | Create and track orders |
| **Inventory Service** | 8082 | Reserve and release stock |
| **Payment Service** | 8083 | Process payments |

---

## How the Saga Pattern Works

OrderFlow uses a **Choreography-based Saga** — no central coordinator. Services react to each other's Kafka events.

### Happy Path (Order Success)

```
1. Client sends POST /api/orders
2. Order Service → saves order (PENDING) → publishes [order.placed]
3. Inventory Service → consumes [order.placed] → reserves stock → publishes [inventory.reserved]
4. Payment Service → consumes [inventory.reserved] → charges payment → publishes [payment.processed]
5. Order Service → consumes [payment.processed] → updates order to CONFIRMED ✅
```

### Failure Path (Payment Fails)

```
1. Payment Service → payment fails → publishes [payment.failed]
2. Inventory Service → consumes [payment.failed] → RELEASES reserved stock (compensating transaction)
3. Order Service → consumes [payment.failed] → updates order to CANCELLED ❌
```

### Kafka Topics

| Topic | Publisher | Consumer |
|---|---|---|
| `order.placed` | Order Service | Inventory Service |
| `inventory.reserved` | Inventory Service | Payment Service |
| `inventory.failed` | Inventory Service | Order Service |
| `payment.processed` | Payment Service | Order Service |
| `payment.failed` | Payment Service | Inventory + Order Service |

---

## Prerequisites

Before running this project, make sure you have the following installed:

### 1. Java 21

```bash
# Install via Homebrew (Mac)
brew install openjdk@21

# Add to PATH
echo 'export PATH="/opt/homebrew/opt/openjdk@21/bin:$PATH"' >> ~/.zshrc
source ~/.zshrc

# Verify
java -version
```

### 2. Maven

```bash
brew install maven
mvn -version
```

### 3. PostgreSQL 15

```bash
brew install postgresql@15
brew services start postgresql@15

# Add to PATH
echo 'export PATH="/opt/homebrew/opt/postgresql@15/bin:$PATH"' >> ~/.zshrc
source ~/.zshrc
```

### 4. Redis

```bash
brew install redis
brew services start redis

# Verify
redis-cli ping
# Expected output: PONG
```

### 5. Apache Kafka

Download the binary (not source) from the official Apache website:

```
https://kafka.apache.org/downloads
```

Download: `kafka_2.13-3.7.0.tgz` (Binary version, ~120MB)

Extract and move to home directory:

```bash
tar -xzf kafka_2.13-3.7.0.tgz
mv kafka_2.13-3.7.0 ~/kafka
```

Verify:

```bash
ls ~/kafka/bin/kafka-server-start.sh
# Should print the path without error
```

---

## Installation & Setup

### Step 1 — Clone the Repository

```bash
git clone https://github.com/your-username/orderflow.git
cd orderflow
```

### Step 2 — Create Databases in PostgreSQL

Connect to PostgreSQL:

```bash
psql postgres
```

Run the following SQL:

```sql
CREATE USER postgres WITH PASSWORD 'password' SUPERUSER;
CREATE DATABASE authdb OWNER postgres;
CREATE DATABASE orderdb OWNER postgres;
CREATE DATABASE inventorydb OWNER postgres;
CREATE DATABASE paymentdb OWNER postgres;
\q
```

> **Note:** Spring Boot will automatically create all tables on first startup via `ddl-auto: update`. You do not need to create tables manually.

### Step 3 — Seed Inventory Data

After starting the inventory service for the first time, add test products. Connect to `inventorydb` and run:

```sql
INSERT INTO inventory (id, product_id, product_name, available_quantity, reserved_quantity, updated_at)
VALUES
  (gen_random_uuid(), 'PROD-001', 'Laptop', 100, 0, NOW()),
  (gen_random_uuid(), 'PROD-002', 'Phone', 200, 0, NOW()),
  (gen_random_uuid(), 'PROD-003', 'Headphones', 50, 0, NOW());
```

### Step 4 — Configure Application Properties

Each service has its own `application.yml`. Update the database credentials if different from defaults:

```yaml
# Example for order-service
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/orderdb
    username: postgres
    password: your_password
```

---

## Running the Project

### Step 1 — Start Redis and PostgreSQL

```bash
brew services start postgresql@15
brew services start redis
```

### Step 2 — Start Zookeeper

Open a dedicated terminal tab and keep it running:

```bash
cd ~/kafka
bin/zookeeper-server-start.sh config/zookeeper.properties
```

Wait until you see: `binding to port 0.0.0.0/0.0.0.0:2181`

### Step 3 — Start Kafka

Open another dedicated terminal tab and keep it running:

```bash
cd ~/kafka
bin/kafka-server-start.sh config/server.properties
```

Wait until you see: `[KafkaServer id=0] started`

### Step 4 — Verify Kafka is Running

```bash
cd ~/kafka
bin/kafka-topics.sh --list --bootstrap-server localhost:9092
```

No error means Kafka is ready.

### Step 5 — Start Spring Boot Services

Start each service in the following order. Wait for `Started ... in X seconds` before starting the next.

**Option A — IntelliJ IDEA (Recommended)**

Open the `orderflow/` root folder in IntelliJ. Run each `Application.java` in this order:

1. `AuthServiceApplication.java`
2. `OrderServiceApplication.java`
3. `InventoryServiceApplication.java`
4. `PaymentServiceApplication.java`
5. `ApiGatewayApplication.java`

**Option B — Terminal**

```bash
# Terminal 1
cd auth-service && mvn spring-boot:run

# Terminal 2
cd order-service && mvn spring-boot:run

# Terminal 3
cd inventory-service && mvn spring-boot:run

# Terminal 4
cd payment-service && mvn spring-boot:run

# Terminal 5 — always start last
cd api-gateway && mvn spring-boot:run
```

### Step 6 — Verify All Services Are Up

```bash
lsof -i :8080,8081,8082,8083,8084 | grep LISTEN
```

All 5 ports should be listed.

---

## API Documentation

Swagger UI is available for each service after startup:

| Service | Swagger URL |
|---|---|
| Auth Service | http://localhost:8084/swagger-ui/index.html |
| Order Service | http://localhost:8081/swagger-ui/index.html |
| Inventory Service | http://localhost:8082/swagger-ui/index.html |
| Payment Service | http://localhost:8083/swagger-ui/index.html |

> All requests in production should go through the **API Gateway on port 8080**, not directly to individual services.

---

## Testing the Flow

Use **Postman** or any HTTP client to test the complete flow.

### 1. Register a User

```
POST http://localhost:8080/api/auth/register
Content-Type: application/json

{
  "username": "testuser",
  "email": "testuser@example.com",
  "password": "password123"
}
```

**Response:**
```json
{
  "accessToken": "eyJhbGci...",
  "refreshToken": "eyJhbGci...",
  "tokenType": "Bearer",
  "accessTokenExpiry": 900000,
  "userId": "uuid",
  "username": "testuser",
  "role": "USER"
}
```

### 2. Login

```
POST http://localhost:8080/api/auth/login
Content-Type: application/json

{
  "username": "testuser",
  "password": "password123"
}
```

Copy the `accessToken` from the response.

### 3. Place an Order

```
POST http://localhost:8080/api/orders
Authorization: Bearer <accessToken>
Content-Type: application/json

{
  "productId": "PROD-001",
  "quantity": 2,
  "totalAmount": 999.99,
  "idempotencyKey": "unique-key-001"
}
```

**Response:** Order created with status `PENDING`

### 4. Check Order Status

Poll this endpoint until status changes from `PENDING` to `CONFIRMED` or `CANCELLED`:

```
GET http://localhost:8080/api/orders/{orderId}
Authorization: Bearer <accessToken>
```

### 5. Refresh Token

When access token expires (after 15 minutes):

```
POST http://localhost:8080/api/auth/refresh
X-Refresh-Token: <refreshToken>
```

### 6. Logout

```
POST http://localhost:8080/api/auth/logout
Authorization: Bearer <accessToken>
```

---

## Project Structure

```
orderflow/
│
├── api-gateway/                    # Spring Cloud Gateway — port 8080
│   └── src/main/java/
│       ├── ApiGatewayApplication.java
│       ├── filter/JwtAuthFilter.java
│       └── util/JwtUtil.java
│
├── auth-service/                   # Authentication — port 8084
│   └── src/main/java/
│       ├── config/SecurityConfig.java
│       ├── config/RedisConfig.java
│       ├── controller/AuthController.java
│       ├── dto/RegisterRequest.java
│       ├── dto/LoginRequest.java
│       ├── dto/AuthResponse.java
│       ├── entity/User.java
│       ├── enums/Role.java
│       ├── repository/UserRepository.java
│       ├── service/AuthService.java
│       └── util/JwtUtil.java
│
├── order-service/                  # Order management — port 8081
│   └── src/main/java/
│       ├── config/KafkaConfig.java
│       ├── config/RedisConfig.java
│       ├── controller/OrderController.java
│       ├── dto/CreateOrderRequest.java
│       ├── dto/OrderEvent.java
│       ├── entity/Order.java
│       ├── enums/OrderStatus.java
│       ├── repository/OrderRepository.java
│       └── service/OrderService.java
│
├── inventory-service/              # Stock management — port 8082
│   └── src/main/java/
│       ├── config/KafkaConfig.java
│       ├── dto/OrderEvent.java
│       ├── entity/Inventory.java
│       ├── repository/InventoryRepository.java
│       └── service/InventoryService.java
│
└── payment-service/                # Payment processing — port 8083
    └── src/main/java/
        ├── config/KafkaConfig.java
        ├── dto/OrderEvent.java
        ├── entity/Payment.java
        ├── enums/PaymentStatus.java
        ├── repository/PaymentRepository.java
        └── service/PaymentService.java
```

---

## Key Concepts

### DB-per-Service Pattern
Each microservice owns its own database. Services cannot directly query each other's databases — the only way to share data is through Kafka events. This ensures complete independence between services.

### Saga Pattern (Choreography)
Distributed transactions are handled without a central coordinator. Each service listens for events and either proceeds or triggers a compensating transaction to undo previous steps.

### Idempotency with Redis
Every order request includes an `idempotencyKey`. Redis stores processed keys for 24 hours. If the same request is sent twice (e.g. network retry), the second request returns the existing order instead of creating a duplicate.

### JWT Authentication at the Edge
JWT tokens are validated **only at the API Gateway**. Individual services never see or validate tokens — they simply read the `X-User-Id` header injected by the gateway. This keeps security logic centralized.

### Token Refresh with Redis
Refresh tokens (7-day lifetime) are stored in Redis. On logout, the token is deleted from Redis — making it immediately invalid even if the JWT signature is still technically valid.

### Compensating Transactions
If payment fails after inventory was already reserved, the Inventory Service listens to `payment.failed` and releases the reserved stock back to available. This is the core of the Saga rollback mechanism.

---

## Daily Development Workflow

```bash
# Start infrastructure
brew services start postgresql@15
brew services start redis

# Terminal Tab 1 — Zookeeper
cd ~/kafka && bin/zookeeper-server-start.sh config/zookeeper.properties

# Terminal Tab 2 — Kafka
cd ~/kafka && bin/kafka-server-start.sh config/server.properties

# Then start all 5 services in IntelliJ
```

### Shutdown

```bash
# Ctrl+C in Kafka terminal
# Ctrl+C in Zookeeper terminal

brew services stop postgresql@15
brew services stop redis
```

---

## Common Issues & Fixes

| Error | Cause | Fix |
|---|---|---|
| `403 Forbidden` on auth endpoints | Spring Security blocking requests | Check `SecurityConfig.java` has `anyRequest().permitAll()` for auth routes |
| `Broker may not be available` | Kafka not running | Start Zookeeper then Kafka |
| `relation does not exist` | Wrong DB in `application.yml` | Check `jpa` is not nested under `datasource` |
| `KafkaTemplate bean not found` | Spring Boot version mismatch | Ensure all services use Spring Boot 3.2.x |
| `MISCONF Redis error` | Redis can't write to disk | Run `redis-cli config set stop-writes-on-bgsave-error no` |
| `MessageConversionException` | Old Kafka messages with wrong type headers | Delete topics and add `spring.json.use.type.headers: false` |

---

## Author

**Abhuday Sudhir**  
B.Tech Computer Science — Jaypee University of Engineering and Technology  
[LinkedIn](https://linkedin.com/in/abhuday-sudhir) • [GitHub](https://github.com/abhuday-sudhir)
