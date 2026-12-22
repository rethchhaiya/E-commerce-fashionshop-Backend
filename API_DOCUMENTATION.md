# API Documentation

Base URL: `http://localhost:8080`

Interactive docs: `http://localhost:8080/swagger-ui.html` (OpenAPI JSON at `/v3/api-docs`). Click **Authorize** and paste the JWT to call protected endpoints.

Authentication: Bearer JWT (`Authorization: Bearer <token>`), except for public endpoints listed below.

Request/response format: `application/json`

---

## Rate limiting

Every `/api/**` request passes through a token-bucket limiter before it reaches a controller, so rejected requests never touch business logic. Limits are applied per rule and per caller, using the bucket key `ratelimit:<rule>:<identity>`. The identity is:

- `user:<customerId>` for an authenticated JWT (the `customerId` claim, falling back to the token subject)
- `ip:<remoteAddr>` for anonymous requests. If `RATE_LIMIT_TRUST_FORWARDED_FOR=true`, the first `X-Forwarded-For` hop is used instead of the socket address. Enable this only behind a proxy you control.

Rules are evaluated in order and the **first match wins**: a login request is charged only to `login`, not to `general`. `OPTIONS` requests and the PayWay callback paths are never limited.

| Rule | Limit | Applies to |
| --- | --- | --- |
| `login` | 5 requests / minute | `POST /api/auth/login` |
| `register` | 3 requests / minute | `POST /api/auth/register` |
| `payment-create` | 5 requests / minute | `POST /api/payment`, `POST /api/payway/checkout`, `POST /api/payway/qr` (shared bucket) |
| `general` | 60 requests / minute | Any other `/api/**` request |

A new bucket starts full, so a caller can send up to the limit immediately. Tokens then refill continuously at `limit / 60s` (for example, the general rule restores about one token per second). Because the auth endpoints are public, their limits are keyed by client IP.

Requests over the limit are rejected with `429 Too Many Requests`, a `Retry-After` header (whole seconds), and this body:

```json
{
  "status": 429,
  "error": "Too Many Requests",
  "message": "You have exceeded the request limit. Please try again later."
}
```

The Redis store is used by default so limits are shared across app instances. For local development without Redis, set `RATE_LIMIT_STORE=memory`; each instance then keeps its own counters. If the store is unreachable, the limiter fails open: the request is allowed and a warning is logged.

| Setting | Env var | Default | Notes |
| --- | --- | --- | --- |
| `app.rate-limit.enabled` | `RATE_LIMIT_ENABLED` | `true` | Set `false` to bypass the limiter |
| `app.rate-limit.store` | `RATE_LIMIT_STORE` | `redis` | `redis` (shared) or `memory` (single instance) |
| `app.rate-limit.trust-forwarded-for` | `RATE_LIMIT_TRUST_FORWARDED_FOR` | `false` | Use `X-Forwarded-For` for the client IP |
| `app.rate-limit.bucket-ttl` | `RATE_LIMIT_BUCKET_TTL` | `3600s` | Redis bucket expiry; an idle, full bucket is dropped and recreated full |

Rule limits, methods, and paths live in `application.properties` under `app.rate-limit.rules[*]` and require a restart to change.

---

## Authentication

### Roles

| Role | Description |
| --- | --- |
| `USER` | Default role for registered customers. Can manage their own profile, addresses, carts, and orders, pay for their own orders, and read the catalog |
| `ADMIN` | Full access to customers, categories, products, variants, addresses, orders, carts, payments, and inventory; can also change payment status |

Tokens expire after 60 minutes by default (`JWT_EXPIRATION_MINUTES`). Send the token on every protected request:

```
Authorization: Bearer eyJhbGciOiJIUzI1NiJ9...
```

### Public endpoints

- `POST /api/auth/register`
- `POST /api/auth/login`
- `POST /api/payway/callback`, `POST /api/payway/qr/callback`
- `GET /api/product`, `GET /api/product/{id}`
- `GET /api/product-variants`, `GET /api/product-variants/{id}`
- `GET /api/category`, `GET /api/category/{id}`
- `GET /api/reviews`, `GET /api/reviews/{id}`

Everything else requires a token.

### POST /api/auth/register

Register a customer and log them in. The account is always created with role `USER`. Returns `201 Created` with the customer and a JWT, so the client can store the token and call protected endpoints without a separate `POST /api/auth/login`.

Request body is the same as `POST /api/customer`:

```json
{
  "userName": "Reth Chhaiya",
  "email": "reth@example.com",
  "phone": "012345678",
  "password": "mysecret123"
}
```

Response:

```json
{
  "customerResponse": {
    "id": 1,
    "userName": "Reth Chhaiya",
    "email": "reth@example.com",
    "phone": "012345678",
    "createdAt": "2026-11-16T17:50:18.974963",
    "role": "USER"
  },
  "tokenResponse": {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresIn": 3600
  }
}
```

Errors: `409` with message `Email already exist`; `429` when the caller exceeds 3 registrations per minute (see [Rate limiting](#rate-limiting)).

### POST /api/auth/login

Returns `200 OK` with a JWT.

```json
{
  "email": "reth@example.com",
  "password": "mysecret123"
}
```

Response:

```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresIn": 3600
}
```

Error: `401` with message `Invalid email or password`; `429` when the caller exceeds 5 login attempts per minute (see [Rate limiting](#rate-limiting)).

### Authorization matrix

| Endpoint | Public | USER | ADMIN |
| --- | --- | --- | --- |
| POST `/api/auth/register`, `/api/auth/login` | yes | — | — |
| GET `/api/product*`, `/api/category*`, `/api/product-variants*` | yes | yes | yes |
| POST/PUT/DELETE product, category | no | no | yes |
| POST `/api/product/{id}/image` (multipart) | no | no | yes |
| POST `/api/product-variants` | no | no | yes |
| PUT/DELETE `/api/product-variants/{id}` | no | yes | yes |
| GET `/api/reviews`, `/api/reviews/{id}` | yes | yes | yes |
| POST `/api/reviews` | no | yes | yes |
| PUT/DELETE `/api/reviews/{id}` | no | own reviews only | any |
| GET `/api/customer` (list) | no | no | yes |
| POST `/api/customer` | no | no | yes |
| GET/PUT `/api/customer/me` | no | self | self |
| GET/PUT `/api/customer/{id}` | no | self only | any |
| DELETE `/api/customer/{id}` | no | no | yes |
| PUT `/api/customer/{id}/role` | no | no | yes |
| POST `/api/address` | no | own `customerId` only | any customer |
| GET `/api/address` | no | own addresses only | all or filtered |
| GET/PUT/DELETE `/api/address/{id}` | no | owner only | any |
| POST `/api/order` | no | own `customerId` only | any customer |
| GET `/api/order` | no | own orders only | all or filtered by `customerId` |
| GET/PUT/DELETE `/api/order/{id}` | no | own orders only | any |
| POST/GET/PUT/DELETE `/api/order-items` | no | own orders' items only | all or filtered by `orderId` |
| GET `/api/inventory` | no | no | yes |
| POST `/api/inventory/adjustments` | no | no | yes |
| POST/GET/DELETE `/api/cart` | no | own carts only | all or filtered |
| POST `/api/cart/{id}/convert` | no | own carts only | any customer |
| POST/GET/PUT/DELETE `/api/cart-items` | no | own carts' items only | all or filtered |
| POST/GET/PUT/DELETE `/api/payment` | no | own orders' payments only | all or filtered |
| PATCH `/api/payment/{id}/status` | no | no | yes |
| GET `/api/shipment` | no | own orders' shipments only | all or filtered by `orderId` |
| POST/PUT/DELETE `/api/shipment` | no | no | yes |
| PATCH `/api/shipment/{id}/status` | no | no | yes |

Requests for another customer's profile, address, order, cart, cart item, payment, or shipment return `404` to avoid revealing that the resource exists. Missing or invalid tokens return `401`; insufficient roles return `403`.

An initial admin can be bootstrapped with the `ADMIN_EMAIL` and `ADMIN_PASSWORD` environment variables, or by promoting an existing customer:

```sql
UPDATE customers SET role = 'ADMIN' WHERE email = 'admin@example.com';
```

---

## Error format

All errors (business, validation, security, and unexpected) use this shape:

```json
{
  "status": 404,
  "error": "Not found",
  "message": "Category not found with id: 999"
}
```

| HTTP status | error value | Meaning |
| --- | --- | --- |
| 400 | Bad request | Invalid parent category, invalid sort field, invalid sort direction, password longer than 72 bytes, order without items, cart without items, order subtotal exceeding the maximum, order discount greater than subtotal, payment amount not equal to the order total, an invalid payment status transition, an invalid shipment status transition, or a shipment moved to `shipped`/`delivered` before the order qualifies |
| 401 | Unauthorized | Missing or invalid token, or invalid login credentials |
| 403 | Forbidden | The token's role or ownership does not allow the operation |
| 404 | Not found | Customer, category, product, product variant, address, order, order item, cart, cart item, payment, shipment, review, parent category, or a variant's product not found; also returned when a USER requests another customer's profile, address, order, cart, payment, or shipment |
| 409 | Duplicate | Email, slug, product name, or SKU already used; a variant is listed twice in an order or already exists in a cart; a customer has already reviewed the product |
| 409 | Conflict | Category cannot be deleted because it still has products; insufficient stock for an order, paid payment, or adjustment; cart already converted to an order |
| 400 | Bad request | Missing or invalid request fields; malformed or unreadable JSON; invalid path/query parameter type. `message` lists the offending fields |
| 405 | Method not allowed | The HTTP method is not supported for the endpoint. The `Allow` header lists the supported methods |
| 413 | Payload too large | An uploaded image exceeds the 5 MB limit |
| 409 | Conflict | A database constraint was violated (for example a unique key or a required value). The response does not expose SQL or constraint details |
| 429 | Too Many Requests | The caller exceeded a rate limit. The `Retry-After` header gives the number of seconds to wait. See [Rate limiting](#rate-limiting) |
| 500 | Internal server error | An unexpected server error. The response never includes exception messages or stack traces |

---

## Customers

### Customer fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| userName | string | yes | `"Reth Chhaiya"` | Max 100 characters |
| email | string | yes | `"reth@example.com"` | Must be a valid email address |
| phone | string | yes | `"012345678"` | Max 20 characters |
| password | string | yes | `"mysecret123"` | Plain-text password. 8 characters minimum, 72 bytes maximum. The server stores a BCrypt hash |

`role` is assigned by the server and is never accepted in request bodies.

### Customer response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| userName | string | `"Reth Chhaiya"` | |
| email | string | `"reth@example.com"` | |
| phone | string | `"012345678"` | |
| createdAt | string | `"2026-11-16T17:50:18.974963"` | ISO date-time, set by the server |
| role | string | `"USER"` | `ADMIN` or `USER`. Assigned by the server |

The server stores `password` as a BCrypt hash; the hash is never returned in responses.

### POST /api/customer

Create a customer. **ADMIN only.** The account is created with role `USER`; use `PUT /api/customer/{id}/role` to promote it, or `POST /api/auth/register` for public registration. Returns `201 Created`.

```json
{
  "userName": "Reth Chhaiya",
  "email": "reth@example.com",
  "phone": "012345678",
  "password": "mysecret123"
}
```

Response:

```json
{
  "id": 1,
  "userName": "Reth Chhaiya",
  "email": "reth@example.com",
  "phone": "012345678",
  "createdAt": "2026-11-16T17:50:18.974963",
  "role": "USER"
}
```

Error: `409` with message `Email already exist`.

### GET /api/customer

**ADMIN only.** Returns `200 OK` with an array of customers. Empty array if none exist.

```json
[
  {
    "id": 1,
    "userName": "Reth Chhaiya",
    "email": "reth@example.com",
    "phone": "012345678",
    "createdAt": "2026-11-16T17:50:18.974963",
    "role": "USER"
  }
]
```

### GET /api/customer/{id}

Returns `200 OK` with one customer. A `USER` can read only their own profile; `ADMIN` can read any profile.

Example: `GET /api/customer/1`

```json
{
  "id": 1,
  "userName": "Reth Chhaiya",
  "email": "reth@example.com",
  "phone": "012345678",
  "createdAt": "2026-11-16T17:50:18.974963",
  "role": "USER"
}
```

Error: `404` with message `Customer not found`. Also returned when a `USER` requests another customer's profile.

### PUT /api/customer/{id}

Update all fields of a customer. A `USER` can update only their own profile; `ADMIN` can update any profile. Send the same body as POST. Returns `200 OK` with the updated customer.

Example: `PUT /api/customer/1`

```json
{
  "userName": "Reth Chhaiya Jr",
  "email": "reth.jr@example.com",
  "phone": "987654321",
  "password": "newsecret123"
}
```

Response:

```json
{
  "id": 1,
  "userName": "Reth Chhaiya Jr",
  "email": "reth.jr@example.com",
  "phone": "987654321",
  "createdAt": "2026-11-16T17:50:18.974963",
  "role": "USER"
}
```

Send the plain-text password again; the server stores a new BCrypt hash. `role` cannot be changed through this endpoint.

Errors:
- `404` with message `Customer not found` (also when a `USER` targets another customer)
- `409` with message `Email already exist`

### GET /api/customer/me

Returns `200 OK` with the authenticated customer's profile.

### PUT /api/customer/me

Updates the authenticated customer's profile. Send the same body as `PUT /api/customer/{id}`.

### PUT /api/customer/{id}/role

**ADMIN only.** Change a customer's role.

```json
{
  "role": "ADMIN"
}
```

Returns `200 OK` with the updated customer. Error: `404` with message `Customer not found`.

### DELETE /api/customer/{id}

**ADMIN only.** Returns `200 OK` with an empty body. A `USER` cannot delete their own account.

Example: `DELETE /api/customer/1`

Error: `404` with message `Customer not found`.

---

## Addresses

### Address fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| customerId | number | yes | `1` | ID of an existing customer. A `USER` must use their own customer ID; `ADMIN` can use any |
| recipientName | string | yes | `"Reth Chhaiya"` | Max 255 characters |
| phone | string | yes | `"012345678"` | Max 20 characters |
| addressLine | string | yes | `"Street 1, Sangkat 2"` | Max 255 characters |
| city | string | yes | `"Phnom Penh"` | Max 100 characters |
| province | string | yes | `"Phnom Penh"` | Max 100 characters |
| isDefault | boolean | no | `true` | Defaults to `false` on create. On update, omit it to keep the current value. Setting it to `true` unsets the customer's previous default address |

### Address response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| customerId | number | `1` | |
| recipientName | string | `"Reth Chhaiya"` | |
| phone | string | `"012345678"` | |
| addressLine | string | `"Street 1, Sangkat 2"` | |
| city | string | `"Phnom Penh"` | |
| province | string | `"Phnom Penh"` | |
| isDefault | boolean | `true` | A customer has at most one default address. Deleting the default promotes the remaining address with the lowest id |

### POST /api/address

Create an address for the authenticated `USER`, or for any customer when called by an `ADMIN`. Returns `201 Created`.

```json
{
  "customerId": 1,
  "recipientName": "Reth Chhaiya",
  "phone": "012345678",
  "addressLine": "Street 1, Sangkat 2",
  "city": "Phnom Penh",
  "province": "Phnom Penh",
  "isDefault": true
}
```

Response:

```json
{
  "id": 1,
  "customerId": 1,
  "recipientName": "Reth Chhaiya",
  "phone": "012345678",
  "addressLine": "Street 1, Sangkat 2",
  "city": "Phnom Penh",
  "province": "Phnom Penh",
  "isDefault": true
}
```

Errors:
- `403` when a `USER` uses another customer's `customerId`
- `404` with message `Customer not found` (`ADMIN` only)

### GET /api/address

Returns `200 OK` with an array of addresses. Empty array if none exist. A `USER` only ever receives their own addresses; `ADMIN` receives all addresses or filters by `customerId`.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| customerId | number | not set | `1` | `ADMIN` only. When set, only addresses belonging to this customer are returned. Ignored for `USER` |

Examples:
- `GET /api/address`
- `GET /api/address?customerId=1` (`ADMIN`)

```json
[
  {
    "id": 1,
    "customerId": 1,
    "recipientName": "Reth Chhaiya",
    "phone": "012345678",
    "addressLine": "Street 1, Sangkat 2",
    "city": "Phnom Penh",
    "province": "Phnom Penh",
    "isDefault": true
  }
]
```

### GET /api/address/{id}

Returns `200 OK` with one address. A `USER` can read only their own addresses; `ADMIN` can read any.

Example: `GET /api/address/1`

```json
{
  "id": 1,
  "customerId": 1,
  "recipientName": "Reth Chhaiya",
  "phone": "012345678",
  "addressLine": "Street 1, Sangkat 2",
  "city": "Phnom Penh",
  "province": "Phnom Penh",
  "isDefault": true
}
```

Error: `404` with message `Address not found with id: 999` (also when a `USER` requests another customer's address).

### PUT /api/address/{id}

Update all fields of an address. A `USER` can update only their own addresses; `ADMIN` can update any. Send the same body as POST. Returns `200 OK` with the updated address.

Example: `PUT /api/address/1`

```json
{
  "customerId": 1,
  "recipientName": "Reth Chhaiya Jr",
  "phone": "987654321",
  "addressLine": "Street 9, Sangkat 3",
  "city": "Phnom Penh",
  "province": "Phnom Penh",
  "isDefault": false
}
```

Response:

```json
{
  "id": 1,
  "customerId": 1,
  "recipientName": "Reth Chhaiya Jr",
  "phone": "987654321",
  "addressLine": "Street 9, Sangkat 3",
  "city": "Phnom Penh",
  "province": "Phnom Penh",
  "isDefault": false
}
```

Errors:
- `404` with message `Address not found with id: 999` (also when a `USER` targets another customer's address)
- `403` when a `USER` tries to move an address to another customer
- `404` with message `Customer not found` (`ADMIN` only)

Note: if `isDefault` is omitted, the current value is kept. Setting it to `true` unsets the customer's previous default address.

### DELETE /api/address/{id}

Returns `200 OK` with an empty body. A `USER` can delete only their own addresses; `ADMIN` can delete any.

If the deleted address was the default, the remaining address with the lowest id for that customer becomes the new default.

Example: `DELETE /api/address/1`

Error: `404` with message `Address not found with id: 999` (also when a `USER` targets another customer's address).

---

## Categories

`GET /api/category` and `GET /api/category/{id}` are public. `POST`, `PUT`, and `DELETE` require `ADMIN`.

### Category fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| parentId | number or null | no | `1` | ID of the parent category. Use `null` for a top-level category |
| name | string | yes | `"T-Shirts"` | Max 255 characters |
| slug | string | yes | `"t-shirts"` | Max 255 characters, must be unique |

### Category response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `2` | Generated by the server |
| parentId | number or null | `1` | `null` for a top-level category |
| name | string | `"T-Shirts"` | |
| slug | string | `"t-shirts"` | |

### POST /api/category

Create a category. Returns `201 Created`.

Top-level category (no parent):

```json
{
  "parentId": null,
  "name": "Clothing",
  "slug": "clothing"
}
```

Child category (parent is category `1`):

```json
{
  "parentId": 1,
  "name": "T-Shirts",
  "slug": "t-shirts"
}
```

Response:

```json
{
  "id": 2,
  "parentId": 1,
  "name": "T-Shirts",
  "slug": "t-shirts"
}
```

Errors:
- `409` with message `Category slug already exists: t-shirts`
- `404` with message `Parent category not found with id: 999`
- `400` with message `A category cannot be its own parent`

### GET /api/category

Returns `200 OK` with an array of categories. Empty array if none exist.

```json
[
  {
    "id": 1,
    "parentId": null,
    "name": "Clothing",
    "slug": "clothing"
  },
  {
    "id": 2,
    "parentId": 1,
    "name": "T-Shirts",
    "slug": "t-shirts"
  }
]
```

### GET /api/category/{id}

Returns `200 OK` with one category.

Example: `GET /api/category/2`

```json
{
  "id": 2,
  "parentId": 1,
  "name": "T-Shirts",
  "slug": "t-shirts"
}
```

Error: `404` with message `Category not found with id: 999`.

### PUT /api/category/{id}

Update all fields of a category. Send the same body as POST. Returns `200 OK` with the updated category.

Example: `PUT /api/category/2`

```json
{
  "parentId": 1,
  "name": "Casual Shirts",
  "slug": "casual-shirts"
}
```

Response:

```json
{
  "id": 2,
  "parentId": 1,
  "name": "Casual Shirts",
  "slug": "casual-shirts"
}
```

Errors:
- `404` with message `Category not found with id: 999`
- `409` with message `Category slug already exists: t-shirts`
- `404` with message `Parent category not found with id: 999`
- `400` with message `A category cannot be its own parent`

Note: changing `parentId` to one of the category's own children is not checked by the API.

### DELETE /api/category/{id}

Returns `200 OK` with an empty body. Child categories are kept and their `parentId` becomes `null`.

Example: `DELETE /api/category/1`

Errors:
- `404` with message `Category not found with id: 999`
- `409` with message `Cannot delete category with id: 1 because it still has products`

---

## Products

`GET /api/product` and `GET /api/product/{id}` are public. `POST`, `PUT`, and `DELETE` require `ADMIN`.

### Product fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| categoryId | number | yes | `2` | ID of an existing category |
| name | string | yes | `"Cotton T-Shirt"` | Max 255 characters, unique inside the category |
| description | string | no | `"100% cotton, medium, blue"` | Max 2000 characters |
| imageUrl | string | no | `"https://example.com/images/cotton-tshirt.jpg"` | Max 2048 characters. Optional image URL; normally set by `POST /api/product/{id}/image` |
| isActive | boolean | no | `true` | Defaults to `true` on create. On update, omit it to keep the current value |
| discountPercentage | number | no | `10.00` | Percentage off, `0`–`100` with up to 2 decimals. Defaults to `0` on create; omit on update to keep the current value |

### Product response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| categoryId | number | `2` | |
| name | string | `"Cotton T-Shirt"` | |
| description | string or null | `"100% cotton, medium, blue"` | |
| imageUrl | string or null | `"https://example.com/images/cotton-tshirt.jpg"` | Optional image URL; `null` when no image is set |
| isActive | boolean | `true` | |
| discountPercentage | number | `10.00` | Percentage off, `0`–`100` |
| createdAt | string | `"2026-11-17T14:10:00.123456"` | ISO date-time, set by the server |

### POST /api/product

Create a product. Returns `201 Created`.

```json
{
  "categoryId": 2,
  "name": "Cotton T-Shirt",
  "description": "100% cotton, medium, blue",
  "imageUrl": "https://example.com/images/cotton-tshirt.jpg",
  "isActive": true,
  "discountPercentage": 10.00
}
```

Response:

```json
{
  "id": 1,
  "categoryId": 2,
  "name": "Cotton T-Shirt",
  "description": "100% cotton, medium, blue",
  "imageUrl": "https://example.com/images/cotton-tshirt.jpg",
  "isActive": true,
  "discountPercentage": 10.00,
  "createdAt": "2026-11-17T14:10:00.123456"
}
```

Errors:
- `404` with message `Category not found with id: 999`
- `409` with message `Product name already exists in this category: Cotton T-Shirt`

### GET /api/product

Returns `200 OK` with an array of products. Empty array if none exist. Products are newest first by default.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| sortBy | string | `createdAt` | `name` | Allowed: `id`, `name`, `createdAt`, `isActive` |
| direction | string | `desc` | `asc` | Allowed: `asc`, `desc` |
| active | boolean | not set | `true` | When set, only products with this `isActive` value are returned |

Examples:
- `GET /api/product` newest first
- `GET /api/product?sortBy=name&direction=asc` by name A-Z
- `GET /api/product?active=true&sortBy=createdAt&direction=desc` active products, newest first

```json
[
  {
    "id": 1,
    "categoryId": 2,
    "name": "Cotton T-Shirt",
    "description": "100% cotton, medium, blue",
    "imageUrl": "https://example.com/images/cotton-tshirt.jpg",
    "isActive": true,
    "discountPercentage": 10.00,
    "createdAt": "2026-11-17T14:10:00.123456"
  }
]
```

Errors:
- `400` with message `Invalid sort field: price. Allowed values: id, name, createdAt, isActive`
- `400` with message `Invalid sort direction: down. Allowed values: asc, desc`

### GET /api/product/{id}

Returns `200 OK` with one product.

Example: `GET /api/product/1`

```json
{
  "id": 1,
  "categoryId": 2,
  "name": "Cotton T-Shirt",
  "description": "100% cotton, medium, blue",
  "imageUrl": "https://example.com/images/cotton-tshirt.jpg",
  "isActive": true,
  "createdAt": "2026-11-17T14:10:00.123456"
}
```

Error: `404` with message `Product not found with id: 999`.

### PUT /api/product/{id}

Update all fields of a product. Send the same body as POST. Returns `200 OK` with the updated product.

Example: `PUT /api/product/1`

```json
{
  "categoryId": 2,
  "name": "Cotton T-Shirt Slim Fit",
  "description": "100% cotton, large, black",
  "imageUrl": "https://example.com/images/cotton-tshirt-slim.jpg",
  "isActive": false,
  "discountPercentage": 15.00
}
```

Response:

```json
{
  "id": 1,
  "categoryId": 2,
  "name": "Cotton T-Shirt Slim Fit",
  "description": "100% cotton, large, black",
  "imageUrl": "https://example.com/images/cotton-tshirt-slim.jpg",
  "isActive": false,
  "discountPercentage": 15.00,
  "createdAt": "2026-11-17T14:10:00.123456"
}
```

Errors:
- `404` with message `Product not found with id: 999`
- `404` with message `Category not found with id: 999`
- `409` with message `Product name already exists in this category: Cotton T-Shirt Slim Fit`

Note: `createdAt` never changes. If `isActive` or `discountPercentage` is omitted, the current value is kept.

### DELETE /api/product/{id}

Returns `200 OK` with an empty body.

Example: `DELETE /api/product/1`

Error: `404` with message `Product not found with id: 999`.

Deleting a product also deletes its Cloudinary image when one was uploaded through `POST /api/product/{id}/image`.

### Product images (Cloudinary)

Product images are stored on [Cloudinary](https://cloudinary.com). Configure the integration with these settings (environment variables shown):

| Setting | Env var | Default | Notes |
| --- | --- | --- | --- |
| `app.cloudinary.cloud-name` | `CLOUDINARY_CLOUD_NAME` | empty | Cloudinary cloud name |
| `app.cloudinary.api-key` | `CLOUDINARY_API_KEY` | empty | Cloudinary API key |
| `app.cloudinary.api-secret` | `CLOUDINARY_API_SECRET` | empty | Cloudinary API secret |
| `app.cloudinary.folder` | `CLOUDINARY_FOLDER` | `ecommerce/products` | Cloudinary folder for product images |

When the credentials are missing, uploads return `502` with a "Cloudinary is not configured" message.

#### POST /api/product/{id}/image

**ADMIN only.** Upload an image for a product. The request must be `multipart/form-data` with a single `file` part containing an image (for example `image/png` or `image/jpeg`, up to 5 MB). The server uploads the file to Cloudinary, stores the returned secure URL as the product's `imageUrl`, and replaces the previous image (the old Cloudinary asset is deleted after the update commits). Returns `200 OK` with the updated product.

```
curl -X POST http://localhost:8080/api/product/1/image \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@/path/to/photo.png"
```

Response: the same `ProductResponse` shape as `GET /api/product/{id}`, with `imageUrl` set to the Cloudinary secure URL.

Errors:
- `404` with message `Product not found with id: 999`
- `400` with message `Image file is required` when the `file` part is missing or empty
- `400` with message `Only image files are allowed` when the part is not an image
- `413` with message `Image file is too large` when the file exceeds 5 MB
- `502` when Cloudinary is not configured or the upload fails

The Cloudinary `public_id` is stored internally to delete replaced assets; it is never returned by the API.

---

## Product variants

`GET /api/product-variants` and `GET /api/product-variants/{id}` are public. `GET /api/product-variants/admin` is `ADMIN` only and includes `cost`. `POST` requires `ADMIN`. `PUT` and `DELETE` currently require only authentication, so any `USER` can call them.

### Product variant fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| productId | number | yes | `1` | ID of an existing product |
| sku | string | yes | `"TSHIRT-BLK-M"` | Max 100 characters, must be unique across all variants |
| variantName | string | yes | `"Black / Medium"` | Max 255 characters |
| price | number | yes | `19.99` | At least `0`. Up to 8 integer digits and 2 decimals |
| cost | number | yes | `9.50` | At least `0`. Up to 8 integer digits and 2 decimals |
| stockQuantity | integer | no | `25` | At least `0`. Defaults to `0` on create; omit on update to keep the existing value |
| isActive | boolean | no | `true` | Defaults to `true` on create; omit on update to keep the existing value |

### Product variant response fields (public GETs)

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| productId | number | `1` | |
| sku | string | `"TSHIRT-BLK-M"` | |
| variantName | string | `"Black / Medium"` | |
| price | number | `19.99` | |
| stockQuantity | integer | `25` | |
| isActive | boolean | `true` | |
| createdAt | string | `"2026-11-21T10:15:30.123456"` | ISO date-time, set by the server |

`GET /api/product-variants` and `GET /api/product-variants/{id}` never include `cost`. The admin-only `GET /api/product-variants/admin`, `POST`, and `PUT` responses include `cost` in addition to these fields.

### POST /api/product-variants

**ADMIN only.** Create a variant for an existing product. Returns `201 Created`.

```json
{
  "productId": 1,
  "sku": "TSHIRT-BLK-M",
  "variantName": "Black / Medium",
  "price": 19.99,
  "cost": 9.50,
  "stockQuantity": 25,
  "isActive": true
}
```

Response:

```json
{
  "id": 1,
  "productId": 1,
  "sku": "TSHIRT-BLK-M",
  "variantName": "Black / Medium",
  "price": 19.99,
  "cost": 9.50,
  "stockQuantity": 25,
  "isActive": true,
  "createdAt": "2026-11-21T10:15:30.123456"
}
```

Errors:
- `404` with message `Product-variants not found with id: 999` when `productId` does not exist
- `409` with message `SKU already exists`
- `400` with the project error shape for missing or invalid fields (for example `stockQuantity` below `0`)

### GET /api/product-variants

Public. Returns `200 OK` with an array of all variants. Empty array if none exist. There are no filtering, sorting, or pagination parameters.

```json
[
  {
    "id": 1,
    "productId": 1,
    "sku": "TSHIRT-BLK-M",
    "variantName": "Black / Medium",
    "price": 19.99,
    "stockQuantity": 25,
    "isActive": true,
    "createdAt": "2026-11-21T10:15:30.123456"
  }
]
```

### GET /api/product-variants/admin

**ADMIN only.** Returns `200 OK` with an array of all variants including `cost`. Empty array if none exist. There are no filtering, sorting, or pagination parameters.

```json
[
  {
    "id": 1,
    "productId": 1,
    "sku": "TSHIRT-BLK-M",
    "variantName": "Black / Medium",
    "price": 19.99,
    "cost": 9.50,
    "stockQuantity": 25,
    "isActive": true,
    "createdAt": "2026-11-21T10:15:30.123456"
  }
]
```

Errors:
- `401` when no valid token is provided
- `403` when the authenticated user is not an `ADMIN`

### GET /api/product-variants/{id}

Public. Returns `200 OK` with one variant.

Example: `GET /api/product-variants/1`

Error: `404` with message `Product-variants not found with id: 999`.

### PUT /api/product-variants/{id}

Updates a variant. Requires authentication; any `USER` or `ADMIN` can call it. Send the same body as POST. Returns `200 OK` with the updated variant. `createdAt` never changes. Omitted `stockQuantity` and `isActive` keep their existing values; all other fields are required.

Example: `PUT /api/product-variants/1`

```json
{
  "productId": 1,
  "sku": "TSHIRT-BLK-L",
  "variantName": "Black / Large",
  "price": 21.00,
  "cost": 10.00,
  "stockQuantity": 12,
  "isActive": false
}
```

Errors:
- `404` with message `Product-variants not found with id: 999` when the variant or the new `productId` does not exist
- `409` with message `SKU already exists` when another variant already uses the SKU
- `400` with the project error shape for missing or invalid fields (for example `stockQuantity` below `0`)

### DELETE /api/product-variants/{id}

Requires authentication; any `USER` or `ADMIN` can call it. Returns `204 No Content` with an empty body.

Example: `DELETE /api/product-variants/1`

Error: `404` with message `Product-variants not found with id: 999`.

---

## Orders

Every order endpoint requires authentication. There is no separate customer and admin endpoint: a `USER` works only with orders and `customerId` values of their own account, while an `ADMIN` can work with any customer's orders. Every order response includes a `customer` summary (`id`, `userName`, `email`) so an `ADMIN` can tell who placed each order, and an `items` array with the order's line items so the caller can see which products were bought. Items are ordered by their `id`. The internal `unitCost` snapshot is stored but never returned in order responses.

An order must include at least one line item at creation through `items`; a request without items returns `400`. The server reads each variant's current `price` and `cost`, creates the order items, computes `subtotal` from those prices, and checks that stock can cover each line. Creating an order does **not** decrement stock and does not write a `sale` row. There is no way to set `subtotal` directly; it is always derived from the order's items.

Stock is decremented when a payment for the order is first moved to `paid`; that writes one `sale` row per line. `POST`, `PUT`, and `DELETE /api/order-items` check stock but do not change it for unpaid orders; for orders already paid, item changes adjust or restore stock immediately so the paid sale stays in sync. The server controls `discount`: customer-supplied values are ignored, so new orders are stored with `discount = 0` and `total = subtotal`. (Validated promotions will be applied server-side in a future change.) An order is created with status `pending`. The order status is not set through the order endpoints; it is updated by `PATCH /api/payment/{id}/status` as payments move through their lifecycle.

### Order fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| customerId | number | yes | `1` | A `USER` must send their own customer ID; `ADMIN` can use any |
| shippingAddressId | number or null | no | `1` | Must belong to `customerId` when set. Used as a reference only; the address is not re-read into the shipping fields |
| shippingRecipientName | string | yes | `"Reth Chhaiya"` | Max 255 characters |
| shippingPhone | string | yes | `"012345678"` | Max 20 characters |
| shippingAddressLine | string | yes | `"Street 1, Sangkat 2"` | Max 255 characters |
| shippingCity | string | yes | `"Phnom Penh"` | Max 100 characters |
| shippingProvince | string | yes | `"Phnom Penh"` | Max 100 characters |
| items | array | yes on create | see below | Line items to create with the order. At least one item is required on create. The server checks stock and computes `subtotal` from these items; stock is decremented when payment becomes `paid`. Must be omitted or empty on update |
| items[].variantId | number | yes inside an item | `1` | ID of an existing product variant |
| items[].quantity | integer | yes inside an item | `2` | At least `1`. Cannot exceed the variant's `stockQuantity` |

`subtotal`, `discount`, `status`, `total`, `createdAt`, and `updatedAt` are set by the server and are never accepted in request bodies.

### Order response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| customerId | number | `1` | ID of the account that placed the order |
| customer | object | see below | Summary of the account that placed the order. A `USER` only receives their own account; `ADMIN` receives the owner of each order |
| customer.id | number | `1` | Same value as `customerId` |
| customer.userName | string | `"Reth Chhaiya"` | Account user name |
| customer.email | string | `"reth@example.com"` | Account email |
| items | array | see below | Line items of the order. Empty array when the order has no items |
| items[].id | number | `101` | Order item ID |
| items[].variantId | number | `1` | ID of the product variant |
| items[].sku | string | `"NIKE-M-BLK"` | Variant SKU |
| items[].productName | string | `"Nike T-Shirt"` | Product name |
| items[].variantName | string | `"Medium / Black"` | Variant name |
| items[].quantity | integer | `2` | |
| items[].unitPrice | number | `50.00` | Price snapshot when the item was added |
| items[].subtotal | number | `100.00` | `unitPrice * quantity` |
| shippingAddressId | number or null | `1` | `null` when no address was referenced, or after the referenced address is deleted |
| shippingRecipientName | string | `"Reth Chhaiya"` | |
| shippingPhone | string | `"012345678"` | |
| shippingAddressLine | string | `"Street 1, Sangkat 2"` | |
| shippingCity | string | `"Phnom Penh"` | |
| shippingProvince | string | `"Phnom Penh"` | |
| status | string | `"pending"` | One of `pending`, `paid`, `shipped`, `delivered`, `cancelled`, `refunded`. Created as `pending`; changed only through `PATCH /api/payment/{id}/status` |
| subtotal | number | `49.98` | |
| discount | number | `0.00` | Server-controlled; `0` for orders created through the API because customers cannot set a discount |
| total | number | `49.98` | Always `subtotal - discount` |
| createdAt | string | `"2026-11-24T09:30:00.123456"` | ISO date-time, set by the server |
| updatedAt | string | `"2026-11-24T09:30:00.123456"` | ISO date-time, refreshed on update |

### POST /api/order

Create an order. A `USER` can create an order only for their own `customerId`; `ADMIN` can create an order for any customer. `items` must contain at least one line item; the server checks stock and computes `subtotal` from the variants' current prices. Stock is not decremented until a payment is marked `paid`. Returns `201 Created`.

```json
{
  "customerId": 1,
  "shippingAddressId": 1,
  "shippingRecipientName": "Reth Chhaiya",
  "shippingPhone": "012345678",
  "shippingAddressLine": "Street 1, Sangkat 2",
  "shippingCity": "Phnom Penh",
  "shippingProvince": "Phnom Penh",
  "items": [
    { "variantId": 1, "quantity": 2 }
  ]
}
```

Response:

```json
{
  "id": 1,
  "customerId": 1,
  "customer": {
    "id": 1,
    "userName": "Reth Chhaiya",
    "email": "reth@example.com"
  },
  "shippingAddressId": 1,
  "shippingRecipientName": "Reth Chhaiya",
  "shippingPhone": "012345678",
  "shippingAddressLine": "Street 1, Sangkat 2",
  "shippingCity": "Phnom Penh",
  "shippingProvince": "Phnom Penh",
  "status": "pending",
  "subtotal": 49.98,
  "discount": 0.00,
  "total": 49.98,
  "items": [
    {
      "id": 101,
      "variantId": 1,
      "sku": "TSHIRT-BLK-M",
      "productName": "Cotton T-Shirt",
      "variantName": "Black / Medium",
      "quantity": 2,
      "unitPrice": 24.99,
      "subtotal": 49.98
    }
  ],
  "createdAt": "2026-11-24T09:30:00.123456",
  "updatedAt": "2026-11-24T09:30:00.123456"
}
```

Errors:
- `403` with message `Access denied` when a `USER` sends another customer's `customerId`
- `404` with message `Customer not found` when `customerId` does not exist
- `404` with message `Address not found with id: 999` when `shippingAddressId` does not exist or does not belong to `customerId`
- `404` with message `Product-variants not found with id: 999` when an item's `variantId` does not exist
- `409` with message `Insufficient stock for SKU ...` when an item's `quantity` exceeds the variant's stock
- `409` with message `This variant is already in the order` when a variant appears twice in `items`
- `400` with message `Order must contain at least one item`
- `400` with message `Order subtotal exceeds the maximum allowed value`
- `400` with message `Order total must be greater than zero`
- `400` (Spring default) for missing or invalid fields

### GET /api/order

Returns `200 OK` with an array of orders. A `USER` only ever receives their own orders; `ADMIN` receives all orders or filters by `customerId`. The response is not sorted or paginated.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| customerId | number | not set | `1` | `ADMIN` only. When set, only orders belonging to this customer are returned. Ignored for `USER` |

Examples:
- `GET /api/order`
- `GET /api/order?customerId=1` (`ADMIN`)

```json
[
  {
    "id": 1,
    "customerId": 1,
    "customer": {
      "id": 1,
      "userName": "Reth Chhaiya",
      "email": "reth@example.com"
    },
    "shippingAddressId": 1,
    "shippingRecipientName": "Reth Chhaiya",
    "shippingPhone": "012345678",
    "shippingAddressLine": "Street 1, Sangkat 2",
    "shippingCity": "Phnom Penh",
    "shippingProvince": "Phnom Penh",
    "status": "pending",
    "subtotal": 49.98,
    "discount": 0.00,
    "total": 49.98,
    "items": [
      {
        "id": 101,
        "variantId": 1,
        "sku": "TSHIRT-BLK-M",
        "productName": "Cotton T-Shirt",
        "variantName": "Black / Medium",
        "quantity": 2,
        "unitPrice": 24.99,
        "subtotal": 49.98
      }
    ],
    "createdAt": "2026-11-24T09:30:00.123456",
    "updatedAt": "2026-11-24T09:30:00.123456"
  }
]
```

### GET /api/order/{id}

Returns `200 OK` with one order. A `USER` can read only their own orders; `ADMIN` can read any.

Example: `GET /api/order/1`

```json
{
  "id": 1,
  "customerId": 1,
  "customer": {
    "id": 1,
    "userName": "Reth Chhaiya",
    "email": "reth@example.com"
  },
  "shippingAddressId": 1,
  "shippingRecipientName": "Reth Chhaiya",
  "shippingPhone": "012345678",
  "shippingAddressLine": "Street 1, Sangkat 2",
  "shippingCity": "Phnom Penh",
  "shippingProvince": "Phnom Penh",
  "status": "pending",
  "subtotal": 49.98,
  "discount": 0.00,
  "total": 49.98,
  "items": [
    {
      "id": 101,
      "variantId": 1,
      "sku": "TSHIRT-BLK-M",
      "productName": "Cotton T-Shirt",
      "variantName": "Black / Medium",
      "quantity": 2,
      "unitPrice": 24.99,
      "subtotal": 49.98
    }
  ],
  "createdAt": "2026-11-24T09:30:00.123456",
  "updatedAt": "2026-11-24T09:30:00.123456"
}
```

Error: `404` with message `Order not found with id: 999` (also when a `USER` requests another customer's order).

### PUT /api/order/{id}

**Pending only.** Update the shipping fields of an order. A `USER` can update only their own orders and must keep their own `customerId`; `ADMIN` can update any order. Updates are allowed only while the order status is `pending`; this applies to admins too. Any other status returns `409` before any fields change or totals are recalculated. There is no admin adjustment workflow for non-pending orders yet. `items` is create-only: send it empty or omit it. Customer-supplied `discount` values are ignored and an existing server-assigned discount is preserved. The server recomputes `subtotal` from the order's existing items and derives `total` from the existing `discount`, then refreshes `updatedAt`. Returns `200 OK` with the updated order.

Example: `PUT /api/order/1`

```json
{
  "customerId": 1,
  "shippingAddressId": 1,
  "shippingRecipientName": "Reth Chhaiya Jr",
  "shippingPhone": "987654321",
  "shippingAddressLine": "Street 9, Sangkat 3",
  "shippingCity": "Phnom Penh",
  "shippingProvince": "Phnom Penh"
}
```

Response:

```json
{
  "id": 1,
  "customerId": 1,
  "customer": {
    "id": 1,
    "userName": "Reth Chhaiya",
    "email": "reth@example.com"
  },
  "shippingAddressId": 1,
  "shippingRecipientName": "Reth Chhaiya Jr",
  "shippingPhone": "987654321",
  "shippingAddressLine": "Street 9, Sangkat 3",
  "shippingCity": "Phnom Penh",
  "shippingProvince": "Phnom Penh",
  "status": "pending",
  "subtotal": 59.98,
  "discount": 0.00,
  "total": 59.98,
  "items": [
    {
      "id": 101,
      "variantId": 1,
      "sku": "TSHIRT-BLK-M",
      "productName": "Cotton T-Shirt",
      "variantName": "Black / Medium",
      "quantity": 2,
      "unitPrice": 29.99,
      "subtotal": 59.98
    }
  ],
  "createdAt": "2026-11-24T09:30:00.123456",
  "updatedAt": "2026-11-24T11:45:12.654321"
}
```

`createdAt` never changes; `status` is not modified by this endpoint. Updates are rejected with `409` unless the order is `pending`. For pending orders, `updatedAt` is refreshed and `subtotal`/`total` are recomputed from the order's existing items and its existing server-assigned `discount` on every update. If the order has no items, `subtotal` becomes `0`; an order whose `subtotal` is greater than `0` must have a total greater than `0`. The response still includes the order's existing `items`. Sending a non-empty `items` returns `400`; use `/api/order-items` to change existing line items.

Errors:
- `404` with message `Order not found with id: 999` (also when a `USER` targets another customer's order)
- `403` with message `Access denied` when a `USER` sends another customer's `customerId`
- `409` with message `Orders can only be updated while the order is pending`
- `404` with message `Customer not found`
- `404` with message `Address not found with id: 999`
- `400` with message `Order items can only be set when creating an order; use /api/order-items`
- `400` with message `Order subtotal exceeds the maximum allowed value`
- `400` with message `Discount cannot be greater than subtotal`

### DELETE /api/order/{id}

Returns `200 OK` with an empty body. A `USER` can delete only their own orders; `ADMIN` can delete any.

Hard deletion is allowed only when the order is `pending` and has no payments and no shipments. In every other case the request returns `409` with message `Only pending orders without payments or shipments can be deleted. Cancel or refund the order instead.` and nothing is changed. Pending orders have no inventory ledger rows, so deleting one leaves stock unchanged.

Example: `DELETE /api/order/1`

Errors:
- `404` with message `Order not found with id: 999` (also when a `USER` targets another customer's order)
- `409` with message `Only pending orders without payments or shipments can be deleted. Cancel or refund the order instead.`

Note: deleting a customer that still has orders is blocked by a database foreign key and fails with a server error. Deleting a referenced address is allowed; the order keeps its shipping field values and its `shippingAddressId` becomes `null`.

---

## Inventory

Every inventory endpoint requires `ADMIN`. The ledger is append-only: there are no update or delete endpoints. The first `paid` payment for an order writes one `sale` row per line item; changing or deleting items of a paid order writes `sale` or `returned` rows; refunding a paid payment writes `returned` rows; deleting a pending order writes no ledger rows (deletion is rejected for orders with payments or shipments); admins record manual `restock`, `adjustment`, and `damage` rows. Creating an unpaid order writes no ledger rows.

Prefer `POST /api/inventory/adjustments` for manual stock changes. `PUT /api/product-variants/{id}` can still set `stockQuantity` directly and does not write a ledger row.

### Inventory transaction response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `5` | Generated by the server |
| variantId | number | `1` | Variant whose stock changed |
| changeQty | integer | `-2` | Positive = stock in, negative = stock out. Never `0` |
| reason | string | `"sale"` | `sale`, `returned`, `restock`, `adjustment`, `damage`, or `cancellation` |
| orderId | number or null | `1` | Order that caused the change, when applicable |
| createdBy | number | `2` | Customer ID of the authenticated user who caused the change |
| note | string or null | `"Supplier delivery"` | Free-text detail, max 255 characters |
| createdAt | string | `"2026-11-25T15:31:00.123456"` | ISO date-time, set by the server |

### POST /api/inventory/adjustments

**ADMIN only.** Change a variant's stock and append a ledger row. Returns `201 Created`.

```json
{
  "variantId": 1,
  "changeQty": 10,
  "reason": "restock",
  "note": "Supplier delivery"
}
```

Response:

```json
{
  "id": 5,
  "variantId": 1,
  "changeQty": 10,
  "reason": "restock",
  "orderId": null,
  "createdBy": 1,
  "note": "Supplier delivery",
  "createdAt": "2026-11-25T15:31:00.123456"
}
```

Rules:
- `changeQty` cannot be `0`.
- `sale` cannot be used here; sales are recorded automatically from orders.
- `restock`, `returned`, and `cancellation` require a positive `changeQty`.
- `damage` requires a negative `changeQty`.
- `adjustment` accepts either sign.
- The resulting `stockQuantity` cannot be negative.

Errors:
- `400` with message `changeQty must not be zero`
- `400` with message `Sales are recorded automatically from orders`
- `400` with message `changeQty must be positive for reason ...` or `changeQty must be negative for reason damage`
- `404` with message `Product-variants not found with id: 999`
- `409` with message `Insufficient stock for SKU ...`

### GET /api/inventory

**ADMIN only.** Returns `200 OK` with ledger rows, newest first.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| variantId | number | not set | `1` | Only rows for this variant |
| orderId | number | not set | `1` | Only rows for this order |

Both filters can be combined. Examples: `GET /api/inventory`, `GET /api/inventory?variantId=1`, `GET /api/inventory?orderId=1`, `GET /api/inventory?variantId=1&orderId=1`.

```json
[
  {
    "id": 5,
    "variantId": 1,
    "changeQty": -2,
    "reason": "sale",
    "orderId": 1,
    "createdBy": 2,
    "note": null,
    "createdAt": "2026-11-25T15:31:00.123456"
  }
]
```

---

## Order items

Every order-item endpoint requires authentication. A `USER` works only with items belonging to their own orders; an `ADMIN` can work with any order's items. Order items are the only supported way to change an order's line items after creation.

Creating an item snapshots the variant's current `price` and `cost` into `unitPrice` and `unitCost`, checks stock, and recomputes the order's `subtotal`, `total`, and `updatedAt`. The `unitCost` snapshot is stored internally and is not returned in any response. For unpaid orders, no inventory ledger row or stock change is made; the sale is recorded when the order is marked paid. For already-paid orders, creating, updating, or deleting an item writes `sale` or `returned` rows immediately and recomputes the affected order totals.

### Order item fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| orderId | number | yes | `1` | ID of an existing, accessible order |
| variantId | number | yes | `1` | ID of an existing product variant |
| quantity | integer | yes | `2` | At least `1`. Cannot exceed the variant's `stockQuantity` |

`unitPrice` is a snapshot set by the server and is never accepted in request bodies. `unitCost` is also snapshotted internally but is never accepted in request bodies or returned in responses.

### Order item response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `101` | Generated by the server |
| orderId | number | `1` | |
| variantId | number | `1` | |
| quantity | integer | `2` | |
| unitPrice | number | `24.99` | Price snapshot taken when the item was added |

### POST /api/order-items

Create a line item on an existing order. Returns `201 Created`.

```json
{
  "orderId": 1,
  "variantId": 1,
  "quantity": 2
}
```

Response:

```json
{
  "id": 101,
  "orderId": 1,
  "variantId": 1,
  "quantity": 2,
  "unitPrice": 24.99
}
```

Errors:
- `404` with message `Order not found with id: 999` (also when a `USER` targets another customer's order)
- `404` with message `Product-variants not found with id: 999`
- `409` with message `This variant is already in the order`
- `409` with message `Insufficient stock for SKU ...`
- `400` (Spring default) for missing or invalid fields

### GET /api/order-items

Returns `200 OK` with an array of order items. A `USER` only ever receives items from their own orders; `ADMIN` receives all items or filters by `orderId`. Not sorted or paginated.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| orderId | number | not set | `1` | When set, only items for this order are returned. `ADMIN` may use any order; a `USER` must own it |

Example: `GET /api/order-items?orderId=1`

```json
[
  {
    "id": 101,
    "orderId": 1,
    "variantId": 1,
    "quantity": 2,
    "unitPrice": 24.99
  }
]
```

### GET /api/order-items/{id}

Returns `200 OK` with one item. A `USER` can read only items of their own orders; `ADMIN` can read any.

Example: `GET /api/order-items/101`

Error: `404` with message `Order item not found with id: 999` (also when a `USER` targets an item in another customer's order).

### PUT /api/order-items/{id}

Update an item's order, variant, and quantity. Returns `200 OK` with the updated item. The item may be moved to another accessible order or variant; when the variant changes, the new variant's `price` and `cost` are snapshotted. Stock is adjusted: the previous quantity is returned and the new quantity is sold, or only the delta is applied when the order and variant are unchanged.

Example: `PUT /api/order-items/101`

```json
{
  "orderId": 1,
  "variantId": 1,
  "quantity": 3
}
```

Errors:
- `404` with message `Order item not found with id: 999`
- `404` with message `Order not found with id: 999`
- `404` with message `Product-variants not found with id: 999`
- `409` with message `This variant is already in the order`
- `409` with message `Insufficient stock for SKU ...`
- `400` (Spring default) for missing or invalid fields

### DELETE /api/order-items/{id}

Returns `200 OK` with an empty body. For paid orders, restores the item's quantity to stock (a `returned` ledger row); for unpaid orders, no stock change is made. Recomputes the order totals. A `USER` can delete only items of their own orders; `ADMIN` can delete any.

Example: `DELETE /api/order-items/101`

Error: `404` with message `Order item not found with id: 999`.

---

## Carts

Every cart endpoint requires authentication. A `USER` works only with their own carts; an `ADMIN` can work with any customer's carts. A cart is a container for cart items; `POST /api/cart/{id}/convert` turns its items into an order, records the order in `convertedOrderId`, and clears the cart's items.

### Cart fields (used by POST)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| customerId | number | yes | `1` | A `USER` must use their own customer ID; `ADMIN` can use any |

### Cart response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| customerId | number | `1` | Owner of the cart |
| createdAt | string | `"2026-11-26T10:00:00.123456"` | ISO date-time, set by the server |
| convertedOrderId | number or null | `null` | Order the cart was converted into. `null` until the cart is converted; a converted cart cannot be converted again |

### POST /api/cart

Create a cart for the authenticated `USER`, or for any customer when called by an `ADMIN`. Returns `201 Created`.

```json
{
  "customerId": 1
}
```

Response:

```json
{
  "id": 1,
  "customerId": 1,
  "createdAt": "2026-11-26T10:00:00.123456",
  "convertedOrderId": null
}
```

Errors:
- `403` with message `Access denied` when a `USER` uses another customer's `customerId`
- `404` with message `Customer not found` (`ADMIN` only)

### GET /api/cart

Returns `200 OK` with an array of carts. A `USER` only ever receives their own carts; `ADMIN` receives all carts or filters by `customerId`.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| customerId | number | not set | `1` | `ADMIN` only. When set, only carts belonging to this customer are returned. Ignored for `USER` |

Examples:
- `GET /api/cart`
- `GET /api/cart?customerId=1` (`ADMIN`)

```json
[
  {
    "id": 1,
    "customerId": 1,
    "createdAt": "2026-11-26T10:00:00.123456",
    "convertedOrderId": null
  }
]
```

### GET /api/cart/{id}

Returns `200 OK` with one cart. A `USER` can read only their own carts; `ADMIN` can read any.

Example: `GET /api/cart/1`

Error: `404` with message `Cart not found with id: 999` (also when a `USER` requests another customer's cart).

### DELETE /api/cart/{id}

Returns `200 OK` with an empty body. Deleting a cart also deletes its cart items. A `USER` can delete only their own carts; `ADMIN` can delete any.

Example: `DELETE /api/cart/1`

Error: `404` with message `Cart not found with id: 999`.

### POST /api/cart/{id}/convert

Convert a cart into an order. A `USER` can convert only their own carts; `ADMIN` can convert any customer's cart. The server creates the order from the cart's items using the same rules as `POST /api/order` (current variant prices and stock checks), sets `convertedOrderId` on the cart, and deletes the cart's items. Customer-supplied `discount` values are ignored, so the converted order is stored with `discount = 0` and `total = subtotal`. Stock is decremented later when a payment is marked `paid`. Returns `201 Created` with the created order.

Request body:

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| shippingAddressId | number or null | no | `1` | Must belong to the cart's customer when set |
| shippingRecipientName | string | yes | `"Reth Chhaiya"` | Max 255 characters |
| shippingPhone | string | yes | `"012345678"` | Max 20 characters |
| shippingAddressLine | string | yes | `"Street 1, Sangkat 2"` | Max 255 characters |
| shippingCity | string | yes | `"Phnom Penh"` | Max 100 characters |
| shippingProvince | string | yes | `"Phnom Penh"` | Max 100 characters |

Example: `POST /api/cart/1/convert`

```json
{
  "shippingAddressId": 1,
  "shippingRecipientName": "Reth Chhaiya",
  "shippingPhone": "012345678",
  "shippingAddressLine": "Street 1, Sangkat 2",
  "shippingCity": "Phnom Penh",
  "shippingProvince": "Phnom Penh"
}
```

Response: `201 Created` with the same order shape as `POST /api/order`.

Errors:
- `404` with message `Cart not found with id: 999` (also when a `USER` targets another customer's cart)
- `409` with message `Cart has already been converted to order 1`
- `400` with message `Cart has no items`
- `404` with message `Address not found with id: 999` when `shippingAddressId` does not exist or does not belong to the cart's customer
- `404` with message `Product-variants not found with id: 999`
- `409` with message `Insufficient stock for SKU ...`
- `400` with message `Order total must be greater than zero`
- `400` (Spring default) for missing or invalid fields

If any item is out of stock, the conversion fails and the cart is left unchanged.

---

## Cart items

Every cart-item endpoint requires authentication. A `USER` works only with items in their own carts; an `ADMIN` can work with any cart's items. Cart items do not reserve or change stock; stock is affected when a payment for the resulting order is marked `paid`.

### Cart item fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| cartId | number | yes | `1` | ID of an existing, accessible cart |
| variantId | number | yes | `1` | ID of an existing product variant |
| quantity | integer | yes | `2` | At least `1`. Not checked against stock |

### Cart item response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `10` | Generated by the server |
| cartId | number | `1` | |
| variantId | number | `1` | |
| quantity | integer | `2` | |
| addedAt | string | `"2026-11-26T10:05:00.123456"` | ISO date-time, set by the server |

### POST /api/cart-items

Add a variant to an accessible cart. Returns `201 Created`. A variant can appear only once per cart; to change the quantity, use `PUT`.

```json
{
  "cartId": 1,
  "variantId": 1,
  "quantity": 2
}
```

Response:

```json
{
  "id": 10,
  "cartId": 1,
  "variantId": 1,
  "quantity": 2,
  "addedAt": "2026-11-26T10:05:00.123456"
}
```

Errors:
- `404` with message `Cart not found with id: 999` (also when a `USER` targets another customer's cart)
- `404` with message `Product-variants not found with id: 999`
- `409` with message `This variant is already in the cart`
- `400` (Spring default) for missing or invalid fields

### GET /api/cart-items

Returns `200 OK` with an array of cart items. A `USER` only ever receives items from their own carts; `ADMIN` receives all items or filters by `cartId`.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| cartId | number | not set | `1` | When set, only items for this cart are returned. `ADMIN` may use any cart; a `USER` must own it |

Example: `GET /api/cart-items?cartId=1`

```json
[
  {
    "id": 10,
    "cartId": 1,
    "variantId": 1,
    "quantity": 2,
    "addedAt": "2026-11-26T10:05:00.123456"
  }
]
```

### GET /api/cart-items/{id}

Returns `200 OK` with one item. A `USER` can read only items in their own carts; `ADMIN` can read any.

Example: `GET /api/cart-items/10`

Error: `404` with message `Cart item not found with id: 999` (also when a `USER` targets an item in another customer's cart).

### PUT /api/cart-items/{id}

Update an item's cart, variant, and quantity. Returns `200 OK` with the updated item. The item may be moved to another accessible cart; the duplicate-variant check applies when the cart or variant changes.

Example: `PUT /api/cart-items/10`

```json
{
  "cartId": 1,
  "variantId": 1,
  "quantity": 3
}
```

Errors:
- `404` with message `Cart item not found with id: 999`
- `404` with message `Cart not found with id: 999`
- `404` with message `Product-variants not found with id: 999`
- `409` with message `This variant is already in the cart`
- `400` (Spring default) for missing or invalid fields

### DELETE /api/cart-items/{id}

Returns `200 OK` with an empty body. A `USER` can delete only items in their own carts; `ADMIN` can delete any.

Example: `DELETE /api/cart-items/10`

Error: `404` with message `Cart item not found with id: 999`.

---

## Payments

Every payment endpoint requires authentication. A `USER` works only with payments for their own orders; an `ADMIN` can work with any payment. A payment records how an order is paid; its `amount` must equal the order `total`. Creating a payment does not change stock; the first transition to `paid` decrements stock.

Status changes are made only through `PATCH /api/payment/{id}/status`, which requires `ADMIN` and also updates the related order's status.

### Payment fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| orderId | number | yes | `1` | ID of an existing, accessible order |
| method | string | yes | `"card"` | One of `cash_on_delivery`, `card`, `bank_transfer`, `qr_payment`, `payway`. `payway` is normally created through `POST /api/payway/checkout` |
| amount | number | yes | `49.98` | At least `0`. Up to 12 integer digits and 2 decimals. Must equal the order's `total` |
| transectionRef | string or null | no | `"TXN-12345"` | Max 255 characters. Field name is spelled `transectionRef` |

### Payment response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| orderId | number | `1` | |
| method | string | `"card"` | See the enum above |
| amount | number | `49.98` | |
| status | string | `"pending"` | One of `pending`, `paid`, `failed`, `refunded` |
| transectionRef | string or null | `"TXN-12345"` | |
| paidAt | string or null | `null` | `null` until the payment becomes `paid`; set when the status moves to `paid` |
| paywayTranId | string or null | `"PW1A2B3C4D5E6F7G8H9"` | PayWay transaction ID. `null` for non-PayWay payments |
| paywayApv | string or null | `"619195"` | PayWay approval code once approved |
| paywayStatus | string or null | `"APPROVED"` | Last status reported by PayWay: `PENDING`, `APPROVED`, `DECLINED`, `REFUNDED`, or `CANCELLED` |

### POST /api/payment

Create a payment for an accessible order. `amount` must equal the order's `total`. The payment is created with status `pending` and `paidAt` `null`. Returns `201 Created`.

```json
{
  "orderId": 1,
  "method": "card",
  "amount": 49.98,
  "transectionRef": "TXN-12345"
}
```

Response:

```json
{
  "id": 1,
  "orderId": 1,
  "method": "card",
  "amount": 49.98,
  "status": "pending",
  "transectionRef": "TXN-12345",
  "paidAt": null
}
```

Errors:
- `404` with message `Order not found with id: 999` (also when a `USER` targets another customer's order)
- `400` with message `Payment amount must equal the order total: expected 49.98, got 40.00`
- `400` (Spring default) for missing or invalid fields
- `429` when the shared payment-create limit (5/minute) is exceeded (see [Rate limiting](#rate-limiting))

### GET /api/payment

Returns `200 OK` with an array of payments. A `USER` only ever receives payments for their own orders; `ADMIN` receives all payments or filters by `orderId`.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| orderId | number | not set | `1` | When set, only payments for this order are returned. `ADMIN` may use any order; a `USER` must own it |

Examples:
- `GET /api/payment`
- `GET /api/payment?orderId=1`

```json
[
  {
    "id": 1,
    "orderId": 1,
    "method": "card",
    "amount": 49.98,
    "status": "pending",
    "transectionRef": "TXN-12345",
    "paidAt": null
  }
]
```

### GET /api/payment/{id}

Returns `200 OK` with one payment. A `USER` can read only payments for their own orders; `ADMIN` can read any.

Example: `GET /api/payment/1`

Error: `404` with message `Payment not found with id: 999` (also when a `USER` targets a payment for another customer's order).

### PUT /api/payment/{id}

Update a payment's order, method, amount, and reference. `amount` must equal the (possibly new) order's `total`. Returns `200 OK` with the updated payment. `status` and `paidAt` are not changed by this endpoint.

Example: `PUT /api/payment/1`

```json
{
  "orderId": 1,
  "method": "bank_transfer",
  "amount": 49.98,
  "transectionRef": "TXN-67890"
}
```

Errors:
- `404` with message `Payment not found with id: 999`
- `404` with message `Order not found with id: 999`
- `400` with message `Payment amount must equal the order total: expected 49.98, got 40.00`
- `400` (Spring default) for missing or invalid fields

### PATCH /api/payment/{id}/status

**ADMIN only.** Change a payment's status and optionally its `transectionRef`. Returns `200 OK` with the updated payment.

```json
{
  "status": "paid",
  "transectionRef": "TXN-12345"
}
```

Allowed transitions:

| From | Allowed to |
| --- | --- |
| `pending` | `paid`, `failed` |
| `failed` | `paid` |
| `paid` | `refunded` |
| `refunded` | none |

Setting the same status is accepted as a no-op. Moving to `paid` requires the payment `amount` to still equal the order's current `total`, sets `paidAt`, and decrements stock by writing one `sale` row per order item. This happens only once per order; a second `paid` payment does not decrement stock again. Moving to `refunded` restores that stock with `returned` rows. The related order's status is updated in the same request:

| Payment status | Order status change |
| --- | --- |
| `paid` | `pending` or `cancelled` becomes `paid` |
| `failed` | `pending` becomes `cancelled` |
| `refunded` | `paid`, `shipped`, or `delivered` becomes `refunded` |
| `pending` | no change |

Errors:
- `404` with message `Payment not found with id: 999`
- `400` with message `Cannot change payment status from <current> to <next>`
- `400` with message `Payment amount must equal the order total: expected 49.98, got 40.00` when moving to `paid` with a stale amount
- `409` with message `Insufficient stock for SKU ...` if stock can no longer cover an order item when moving to `paid`
- `400` (Spring default) for missing or invalid fields

### DELETE /api/payment/{id}

Returns `200 OK` with an empty body. A `USER` can delete only payments for their own orders; `ADMIN` can delete any.

Example: `DELETE /api/payment/1`

Error: `404` with message `Payment not found with id: 999`.

Note: an order that still has payments cannot be deleted; `DELETE /api/order/{id}` returns `409` and changes nothing.

---

## PayWay (ABA)

PayWay is ABA Bank's hosted checkout. The API creates a `payway` payment for an order and returns signed form fields; the client submits those fields to PayWay, and PayWay shows the hosted checkout with the methods enabled on the merchant profile (card, ABA PAY, KHQR, wallets). It can also generate a KHQR token directly with PayWay's QR API, for clients that want to render the QR themselves.

Enable it with `PAYWAY_MERCHANT_ID` and `PAYWAY_API_KEY` from your PayWay account. The sandbox base URL defaults to `https://checkout-sandbox.payway.com.kh`; set `PAYWAY_BASE_URL=https://checkout.payway.com.kh` for production. Register `PAYWAY_RETURN_URL` (a public URL) in your PayWay merchant profile so PayWay can POST updates to `/api/payway/callback`. PayWay must also whitelist the domain/IP that calls it.

### POST /api/payway/checkout

Requires authentication. A `USER` can start checkout only for their own order; `ADMIN` can start it for any order. The order must be `pending`. Returns `201 Created` with the signed form.

```json
{ "orderId": 1 }
```

Response:

```json
{
  "paymentId": 12,
  "tranId": "PW1A2B3C4D5E6F7G8H9",
  "amount": 49.98,
  "currency": "USD",
  "method": "POST",
  "actionUrl": "https://checkout-sandbox.payway.com.kh/api/payment-gateway/v1/payments/purchase",
  "scriptUrl": "https://checkout.payway.com.kh/plugins/checkout2-0.js",
  "callbackUrl": "https://your-public-host/api/payway/callback",
  "formFields": {
    "req_time": "20260101120000",
    "merchant_id": "ec000002",
    "tran_id": "PW1A2B3C4D5E6F7G8H9",
    "amount": "49.98",
    "type": "purchase",
    "payment_option": "",
    "currency": "USD",
    "return_params": "12",
    "lifetime": "15",
    "firstname": "Reth Chhaiya",
    "email": "reth@example.com",
    "phone": "012345678",
    "hash": "...",
    "view_type": "",
    "payment_gate": "0"
  }
}
```

The client must submit `formFields` as a `POST` form to `actionUrl` (target `aba_webservice`). For the modal experience, load `scriptUrl` and call `AbaPayway.checkout()` from a classic (non-module) script; for hosted view, submit the form directly. The fields are signed with the merchant API key, so do not change them.

Repeated calls for the same pending order reuse the existing pending `payway` payment and its `tran_id`.

Errors:
- `404` with message `Order not found with id: 999` (also when a `USER` targets another customer's order)
- `400` with message `Order is not payable in status: paid`
- `502` with message `PayWay is not configured: set PAYWAY_MERCHANT_ID and PAYWAY_API_KEY`
- `429` when the shared payment-create limit (5/minute) is exceeded (see [Rate limiting](#rate-limiting))

### POST /api/payway/qr

Requires authentication. Generates a KHQR token for an order with PayWay's QR API. A `USER` can start it only for their own order; `ADMIN` can start it for any order. The order must be `pending`. Returns `201 Created` with the QR data.

```json
{ "orderId": 1 }
```

Response:

```json
{
  "paymentId": 12,
  "tranId": "PW1A2B3C4D5E6F7G8H9",
  "amount": 49.98,
  "currency": "USD",
  "qrString": "00020101021229...",
  "qrImage": "data:image/png;base64,...",
  "abapayDeeplink": "abamobilebank://ababank.com?...",
  "appStore": "https://apps.apple.com/...",
  "playStore": "https://play.google.com/...",
  "expiresAt": "2026-01-01T12:15:00"
}
```

The QR is cached on the payment. Repeated calls for the same order return the cached QR while it is unexpired, so the PayWay `tran_id` is not used for a second generation (PayWay rejects duplicate transaction ids). Once expired, a new pending payment and `tran_id` are created.

Errors:
- `404` with message `Order not found with id: 999` (also when a `USER` targets another customer's order)
- `400` with message `Order is not payable in status: paid`
- `400` with message `PayWay QR amount does not match the payment`
- `502` with a PayWay error message (not configured or QR generation failed)
- `429` when the shared payment-create limit (5/minute) is exceeded (see [Rate limiting](#rate-limiting))

Note: the QR service must be enabled on the PayWay merchant profile, and the callback domain must be whitelisted.

### GET /api/payway/verify/{paymentId}

Requires authentication. Calls PayWay's Check Transaction API for the payment's `tran_id`, reconciles the local payment, and returns the payment. Use this after checkout and for polling; it is the source of truth even when the callback is missed.

When PayWay reports `APPROVED`, the payment moves to `paid`, stock is decremented, and the order becomes `paid` (same rules as `PATCH /api/payment/{id}/status`). `DECLINED`/`CANCELLED` becomes `failed`; `REFUNDED` becomes `refunded`; `PENDING` leaves the payment unchanged. The PayWay amount must equal the payment amount.

Error: `502` with a PayWay error message when PayWay rejects the request.

### POST /api/payway/callback

Public. PayWay POSTs `application/json` here after checkout:

```json
{
  "tran_id": "PW1A2B3C4D5E6F7G8H9",
  "apv": "619195",
  "status": "0",
  "return_params": "12"
}
```

The endpoint looks up the payment by `tran_id`, re-verifies it with PayWay, and reconciles it. It never trusts the callback body alone. Unknown `tran_id` values are ignored and still return `200 OK`. Register this URL as `PAYWAY_RETURN_URL` in your PayWay merchant profile; the URL must be publicly reachable and its domain whitelisted.

### POST /api/payway/qr/callback

Public. PayWay posts KHQR payment events here:

```json
{
  "transaction_id": "3309DCD5BCB94CBD820046CE3",
  "merchant_ref": "3309DCD5BCB94CBD820046CE3",
  "payment_status_code": 0,
  "payment_status": "APPROVED",
  "original_amount": 49.98,
  "original_currency": "USD",
  "payment_amount": 49.98,
  "payment_currency": "USD",
  "apv": "341136"
}
```

The endpoint resolves the payment by the `paymentId` query parameter (embedded in the per-payment `callback_url`), then by `return_params`, then by `merchant_ref` / `transaction_id`. It re-verifies the payment with PayWay and reconciles it, so the body alone is never trusted. Unknown references are ignored and still return `200 OK`. Configure the merchant-level webhook URL in PayWay or rely on the per-transaction `callback_url`; the URL must be public HTTPS and its domain whitelisted.

### PayWay payment fields

PayWay payments are created by `POST /api/payway/checkout` with `method` `payway`. The payment response gains:

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| paywayTranId | string or null | `"PW1A2B3C4D5E6F7G8H9"` | PayWay transaction ID |
| paywayApv | string or null | `"619195"` | PayWay approval code once approved |
| paywayStatus | string or null | `"APPROVED"` | Last PayWay status (`PENDING`, `APPROVED`, `DECLINED`, `REFUNDED`, `CANCELLED`) |
| paywayQrString | string or null | `"00020101021229..."` | KHQR content returned by the QR API |
| paywayQrImage | string or null | `"data:image/png;base64,..."` | KHQR image returned by the QR API |
| paywayQrDeeplink | string or null | `"abamobilebank://..."` | ABA Mobile deeplink for the QR |
| paywayQrExpiresAt | datetime or null | `"2026-01-01T12:15:00"` | When the cached QR expires |

---

## Shipments

Every shipment endpoint requires authentication. Reading shipments uses owner-or-admin access: a `USER` can read shipments for their own orders, while an `ADMIN` can read any. Creating, updating, and deleting shipments requires `ADMIN`. A shipment records how an order is fulfilled; creating one does not change inventory or the order status.

Status changes are made only through `PATCH /api/shipment/{id}/status`, which requires `ADMIN` and may also update the related order's status.

### Shipment fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| orderId | number | yes | `1` | ID of an existing order |
| carrier | string | yes | `"DHL"` | Max 100 characters |
| trackingNumber | string | yes | `"TRK-123456"` | Max 255 characters |

### Shipment response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| orderId | number | `1` | |
| carrier | string | `"DHL"` | |
| trackingNumber | string | `"TRK-123456"` | |
| status | string | `"pending"` | One of `pending`, `shipped`, `in_transit`, `delivered`, `returned` |
| shippedAt | string or null | `null` | Set when the status moves to `shipped` or `delivered` |
| deliveredAt | string or null | `null` | Set when the status moves to `delivered` |

### POST /api/shipment

**ADMIN only.** Create a shipment for an order. The shipment is created with status `pending`, `shippedAt` `null`, and `deliveredAt` `null`. Returns `201 Created`.

```json
{
  "orderId": 1,
  "carrier": "DHL",
  "trackingNumber": "TRK-123456"
}
```

Response:

```json
{
  "id": 1,
  "orderId": 1,
  "carrier": "DHL",
  "trackingNumber": "TRK-123456",
  "status": "pending",
  "shippedAt": null,
  "deliveredAt": null
}
```

Errors:
- `404` with message `Order not found with id: 999`
- `400` (Spring default) for missing or invalid fields

### GET /api/shipment

Returns `200 OK` with an array of shipments. A `USER` only ever receives shipments for their own orders; `ADMIN` receives all shipments or filters by `orderId`.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| orderId | number | not set | `1` | When set, only shipments for this order are returned. `ADMIN` may use any order; a `USER` must own it |

Examples:
- `GET /api/shipment`
- `GET /api/shipment?orderId=1`

```json
[
  {
    "id": 1,
    "orderId": 1,
    "carrier": "DHL",
    "trackingNumber": "TRK-123456",
    "status": "pending",
    "shippedAt": null,
    "deliveredAt": null
  }
]
```

Errors:
- `404` with message `Order not found with id: 999` when `orderId` is set and is not accessible

### GET /api/shipment/{id}

Returns `200 OK` with one shipment. A `USER` can read only shipments for their own orders; `ADMIN` can read any.

Example: `GET /api/shipment/1`

Error: `404` with message `Shipment not found with id: 999` (also when a `USER` targets a shipment for another customer's order).

### PUT /api/shipment/{id}

**ADMIN only.** Update a shipment's order, carrier, and tracking number. Returns `200 OK` with the updated shipment. `status`, `shippedAt`, and `deliveredAt` are not changed by this endpoint.

Example: `PUT /api/shipment/1`

```json
{
  "orderId": 1,
  "carrier": "FedEx",
  "trackingNumber": "TRK-67890"
}
```

Errors:
- `404` with message `Shipment not found with id: 999`
- `404` with message `Order not found with id: 999`
- `400` (Spring default) for missing or invalid fields

### PATCH /api/shipment/{id}/status

**ADMIN only.** Change a shipment's status. Returns `200 OK` with the updated shipment.

```json
{
  "status": "shipped"
}
```

Allowed transitions:

| From | Allowed to |
| --- | --- |
| `pending` | `shipped` |
| `shipped` | `in_transit`, `delivered`, `returned` |
| `in_transit` | `delivered`, `returned` |
| `delivered` | `returned` |
| `returned` | none |

Setting the same status is accepted as a no-op. Moving to `shipped` requires the related order's status to be exactly `paid` and sets `shippedAt`. Moving to `delivered` requires the related order's status to be exactly `shipped`; it sets `shippedAt` if it is still `null` and sets `deliveredAt`. The related order's status is updated in the same request:

| Shipment status | Order status change |
| --- | --- |
| `shipped` | `paid` becomes `shipped` |
| `delivered` | `shipped` becomes `delivered` |
| `pending`, `in_transit`, `returned` | no change |

Errors:
- `404` with message `Shipment not found with id: 999`
- `400` with message `Cannot change shipment status from <current> to <next>`
- `400` with message `Cannot mark shipment as shipped unless the order is paid; order status is <status>`
- `400` with message `Cannot mark shipment as delivered unless the order is shipped; order status is <status>`
- `400` (Spring default) for missing or invalid fields

### DELETE /api/shipment/{id}

**ADMIN only.** Returns `200 OK` with an empty body. Deletes any shipment.

Example: `DELETE /api/shipment/1`

Error: `404` with message `Shipment not found with id: 999`.

Note: an order that still has shipments cannot be deleted; `DELETE /api/order/{id}` returns `409` and changes nothing.

---

## Reviews

`GET /api/reviews` and `GET /api/reviews/{id}` are public. `POST`, `PUT`, and `DELETE` require authentication: a `USER` manages only their own reviews, while an `ADMIN` can manage any review. A customer can review each product at most once. Reviews do not affect stock or order state. Reviews are deleted automatically when their product or customer is deleted.

### Review fields (used by POST and PUT)

| Field | Type | Required | Example | Notes |
| --- | --- | --- | --- | --- |
| productId | number | yes | `1` | ID of an existing product. On update it must equal the review's current `productId`; it cannot be changed |
| rating | integer | yes | `5` | From `1` to `5` |
| comment | string or null | no | `"Great quality"` | Max 2000 characters |

`customerId` is taken from the authenticated user and is never accepted in request bodies.

### Review response fields

| Field | Type | Example | Notes |
| --- | --- | --- | --- |
| id | number | `1` | Generated by the server |
| productId | number | `1` | Product being reviewed |
| customerId | number | `1` | Customer who wrote the review |
| rating | integer | `5` | `1`–`5` |
| comment | string or null | `"Great quality"` | |
| createdAt | string | `"2026-11-30T10:15:30.123456"` | ISO date-time, set by the server; never changes |

### POST /api/reviews

Requires authentication. Create a review for a product as the authenticated customer. Returns `201 Created`.

```json
{
  "productId": 1,
  "rating": 5,
  "comment": "Great quality"
}
```

Response:

```json
{
  "id": 1,
  "productId": 1,
  "customerId": 1,
  "rating": 5,
  "comment": "Great quality",
  "createdAt": "2026-11-30T10:15:30.123456"
}
```

Errors:
- `404` with message `Product not found with id: 999`
- `409` with message `You have already reviewed this product`
- `400` (Spring default) for missing or invalid fields

### GET /api/reviews

Public. Returns `200 OK` with an array of a product's reviews, newest first.

Query parameters:

| Parameter | Type | Default | Example | Notes |
| --- | --- | --- | --- | --- |
| productId | number | required | `1` | Product whose reviews are returned |

Example: `GET /api/reviews?productId=1`

```json
[
  {
    "id": 1,
    "productId": 1,
    "customerId": 1,
    "rating": 5,
    "comment": "Great quality",
    "createdAt": "2026-11-30T10:15:30.123456"
  }
]
```

Errors:
- `404` with message `Product not found with id: 999`
- `400` (Spring default) when `productId` is missing

### GET /api/reviews/{id}

Public. Returns `200 OK` with one review.

Example: `GET /api/reviews/1`

Error: `404` with message `Review not found with id: 999`.

### PUT /api/reviews/{id}

Requires authentication. Updates the `rating` and `comment` of a review. A `USER` can update only their own reviews; `ADMIN` can update any. Send the same body as POST; `productId` must match the review's current product. Returns `200 OK` with the updated review.

Example: `PUT /api/reviews/1`

```json
{
  "productId": 1,
  "rating": 4,
  "comment": "Good, but runs small"
}
```

Response:

```json
{
  "id": 1,
  "productId": 1,
  "customerId": 1,
  "rating": 4,
  "comment": "Good, but runs small",
  "createdAt": "2026-11-30T10:15:30.123456"
}
```

`createdAt` never changes.

Errors:
- `404` with message `Review not found with id: 999`
- `403` with message `Access denied` when a `USER` targets another customer's review
- `400` with message `productId cannot be changed` when `productId` differs from the review's current product
- `400` (Spring default) for missing or invalid fields

### DELETE /api/reviews/{id}

Requires authentication. Returns `200 OK` with an empty body. A `USER` can delete only their own reviews; `ADMIN` can delete any.

Example: `DELETE /api/reviews/1`

Errors:
- `404` with message `Review not found with id: 999`
- `403` with message `Access denied` when a `USER` targets another customer's review
