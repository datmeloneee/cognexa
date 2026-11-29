# Cognexa

Java 25 / Spring Boot API for channel messages, backed by PostgreSQL 18 and pgvector.

## Local setup

1. Copy `.env.example` to `.env` in the project root. Set the database credentials.
2. Generate a random JWT signing key and put the Base64 result into `AUTH_JWT_SECRET`.
   Keep this value private and stable between restarts. Use a separate key for each environment.

   macOS/Linux:
   ```sh
   openssl rand -base64 32
   ```

   Windows PowerShell:
   ```powershell
   $bytes = New-Object byte[] 32
   $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
   $rng.GetBytes($bytes)
   [Convert]::ToBase64String($bytes)
   $rng.Dispose()
   ```

3. Use `AUTH_COOKIE_SECURE=false` for local HTTP. In production, use HTTPS and
   `AUTH_COOKIE_SECURE=true` (the default). Do not commit `.env`. Its values are read
   as Java properties: do not wrap them in quotes; backslashes must be escaped.
4. Run `docker compose up -d postgres`. The default database address is
   `jdbc:postgresql://localhost:5433/cognexa`. Existing database credentials are not
   changed by editing `.env`.
5. Run `CognexaApplication` with Java 25, with the project root as the working directory,
   or run `mvn spring-boot:run`. The API listens on port 8080.

## Authentication

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/auth/csrf` | Obtain a CSRF token and its header name; sets a CSRF cookie |
| POST | `/api/auth/register` | Register and sign in; returns 201 with the public user fields |
| POST | `/api/auth/login` | Sign in using email and password |
| GET | `/api/auth/me` | Get the current user; returns 401 without a valid JWT cookie |
| POST | `/api/auth/logout` | Clear authentication and CSRF cookies; returns 204 |

Registration body:

```json
{"username":"alice","email":"alice@example.com","password":"a-long-unique-password"}
```

Username: 3–50 ASCII letters, digits or underscores. Username and email are stored
in lowercase. Registration rejects an existing username or email with 409. Passwords
must contain at least 12 characters and at most 72 UTF-8 bytes (BCrypt limit).
Passwords are stored only as BCrypt hashes. Clients cannot assign an administrator role.

Login body:

```json
{"email":"alice@example.com","password":"a-long-unique-password"}
```

The HS256-signed JWT is issued in the `cognexa_access` cookie with `HttpOnly`,
`SameSite=Lax`, `Path=/` and a 15-minute lifetime. `Secure` is controlled by
`AUTH_COOKIE_SECURE`. It is never returned in JSON or stored in localStorage.
The server checks signature, issuer, audience, expiration, subject, and whether the
user still exists and is active. `X-User-Id` and Authorization headers do not authenticate.
No HTTP session is created. An absent/invalid token returns 401.

There is no refresh token: after expiration, sign in again. Logout deletes the browser
cookie; it does not revoke a copied JWT on the server. Such a token remains valid until
expiration unless the account is disabled/deleted or the signing key is changed.

### Cookies and CSRF in a browser

Use a frontend served from the same origin as the API, for example through a reverse
proxy or development proxy. Cross-origin CORS access is not enabled by default.
Every modifying request (POST, PATCH, PUT, DELETE), including login, registration and
logout, must send the CSRF token in the header returned by `/api/auth/csrf`, together
with the cookies. Missing or invalid CSRF tokens return 403.

```javascript
async function csrfHeaders() {
  const response = await fetch('/api/auth/csrf', { credentials: 'include' });
  if (!response.ok) throw new Error('Cannot obtain CSRF token');
  const csrf = await response.json();
  return { [csrf.headerName]: csrf.token };
}

async function postJson(path, body) {
  return fetch(path, {
    method: 'POST',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      ...await csrfHeaders(),
    },
    body: JSON.stringify(body),
  });
}

const login = await postJson('/api/auth/login', {
  email: 'alice@example.com',
  password: 'a-long-unique-password',
});
if (!login.ok) throw new Error(`Login failed: ${login.status}`);

const me = await fetch('/api/auth/me', { credentials: 'include' });
console.log(await me.json());

await postJson('/api/auth/logout', {});
```

Successful login/registration and logout clear the old CSRF cookie. Obtain a fresh
token before the next modifying request; the example does this before each POST.
The JWT and CSRF cookies are both HttpOnly; JavaScript gets only the CSRF token from
the dedicated JSON endpoint. Public auth endpoints remain usable with an expired JWT.

## Messages

All message endpoints now require an authenticated user. Existing community membership
and moderation checks continue to apply:

* `POST /api/channels/{channelId}/messages`: create a message, optionally replying to another.
* `GET /api/channels/{channelId}/messages?before={messageId}&limit=50`: read message history.
* `DELETE /api/messages/{messageId}`: soft-delete a message as its author or a moderator.

Users, communities, memberships and channels must exist before posting a message.
Communities and memberships can be managed through the API below. Channel management
is not implemented yet.

## Communities and access control

All endpoints require JWT authentication; every modifying request also requires CSRF.
Creating a community atomically adds its creator as OWNER. The immutable `createdBy`
field records the original creator; current ownership is determined by the OWNER membership.

| Action | Nonmember | MEMBER | MODERATOR | ADMIN | OWNER |
| --- | --- | --- | --- | --- | --- |
| Read PUBLIC community and messages | Yes | Yes | Yes | Yes | Yes |
| Read PRIVATE community and messages | No (404) | Yes | Yes | Yes | Yes |
| Post messages / list members | No | Yes | Yes | Yes | Yes |
| Delete another user's messages | No | No | Yes | Yes | Yes |
| Change name, description, visibility | No | No | No | Yes | Yes |
| Add/remove members, assign MEMBER/MODERATOR | No | No | No | Yes* | Yes |
| Assign/remove ADMIN | No | No | No | No | Yes |
| Transfer ownership / delete community | No | No | No | No | Yes |

*Admins cannot change/remove other admins or the owner. An owner cannot be removed or
demoted via membership endpoints. Ownership is transferred to an existing active member
in one transaction; the previous owner becomes ADMIN. An owner must transfer ownership
before leaving, or delete the community. All membership/ownership mutations lock the
community row to serialize concurrent operations. `AccessService` is the common policy
used by both community and message services; a global user ADMIN role does not bypass it.

PUBLIC communities allow self-joining as MEMBER. PRIVATE communities require a manager
to add the user directly. There is no invitation/approval or ban system. A removed user
can rejoin a PUBLIC community. PRIVATE communities are excluded from outsiders' lists
and return 404 to outsiders on reads and modifications. Public nonmembers receive 403
for operations that require membership. Lists contain at most 100 items per page.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/communities` | Create; creator becomes OWNER |
| GET | `/api/communities?page=0&size=50` | List PUBLIC and own PRIVATE communities |
| GET | `/api/communities/{id}` | Read community |
| PUT | `/api/communities/{id}` | Replace name, description and visibility |
| DELETE | `/api/communities/{id}` | Delete community and dependent data via PostgreSQL cascades |
| GET | `/api/communities/{id}/permissions` | Get own role and allowed actions |
| GET | `/api/communities/{id}/members?page=0&size=50` | List memberships (members only) |
| POST | `/api/communities/{id}/join` | Join PUBLIC community; repeated join preserves role |
| POST | `/api/communities/{id}/leave` | Leave; OWNER receives 409 |
| POST | `/api/communities/{id}/members` | Add existing active user with a permitted role |
| PATCH | `/api/communities/{id}/members/{userId}` | Change membership role |
| DELETE | `/api/communities/{id}/members/{userId}` | Remove membership |
| POST | `/api/communities/{id}/ownership` | Transfer ownership |

Create/update body (`name` and `visibility` required; description can be null):

```json
{"name":"Engineering","description":"Team discussions","visibility":"PRIVATE"}
```

Add member: `{"userId":"<UUID>","role":"MEMBER"}`.
Change role: `{"role":"MODERATOR"}`.
Transfer ownership: `{"userId":"<UUID>"}`.
Role OWNER can only be obtained by creating a community or through ownership transfer.
Duplicate additions return 409. The permissions response includes `canRead`,
`canPostMessages`, `canUpdateCommunity`, `canManageMembers`, `canModerateMessages`,
`canDeleteCommunity`, `canTransferOwnership`, `canJoin`, `canLeave`, and own `role`
(null for a public nonmember). `canManageMembers` is a general capability: target-role
restrictions are still checked on every operation by the server.

## Tests

Run `mvn test` using Java 25. Tests use their own in-memory H2 database, do not read
`.env`, and do not touch the development PostgreSQL. They cover password hashing,
cookie attributes, CSRF, duplicate/invalid registration, login, logout, rejection of
tampered/expired tokens, disabled accounts, and removal of header-based authentication.
Community tests cover visibility filtering, role escalation, owner protection and
transfer, self-joining/leaving, membership management, message access, input validation,
authentication and CSRF. These tests do not validate PostgreSQL migrations, database
cascades or pgvector behavior.
