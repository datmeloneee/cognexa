# Verimenta

Java 25 / Spring Boot application with a Russian-language web interface for communities,
messages, documents and knowledge search, backed by PostgreSQL 18 and pgvector.

## MVP deployment from a JAR

See [the step-by-step guide in Russian](deploy/README.md) for free hosting options,
building a Java 25 JAR, uploading it to a VPS, and running the application with
PostgreSQL/pgvector using Docker Compose. Deployment files live in `deploy/`;
the root Compose file remains the database configuration for local development.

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

## Web interface

Open `http://localhost:8080` after starting the application. The interface is served by
Spring Boot; a separate frontend server, npm installation and build step are not required.
Create an account or sign in with an existing one.

The interface includes community and channel management, membership and role management,
message history and replies, document upload/download and processing statuses, and an
optional AI search panel with channel, thread and community scopes. Managers can add
already registered users by email. Controls follow the current user's permissions.
Destructive actions require confirmation in the interface. Messages cannot be edited.

Navigation collapses on smaller screens. The interface supports keyboard navigation,
Ctrl/Cmd+K for knowledge search, and Enter to send (Shift+Enter inserts a new line).
Message drafts remain in memory while switching channels and are cleared on sign-out.
Messages and document statuses are refreshed every eight seconds while the page is visible.

Requests use same-origin HttpOnly JWT cookies and CSRF tokens. No access token is read
by frontend JavaScript or stored in browser storage. Only the HTML and static assets are
public; API access still requires authentication. When the generator is configured as
`stub`, the search panel explicitly states that answer generation is unavailable and
shows retrieved sources when present.

Client request/security checks can be run with Node.js 22 or newer:

```sh
node --test frontend-tests/*.test.mjs
```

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
Communities, memberships and channels can be managed through the web interface or API.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/communities/{id}/channels?page=0&size=50` | List readable channels, up to 100 per page |
| POST | `/api/communities/{id}/channels` | Create channel as OWNER or ADMIN |
| PUT | `/api/channels/{id}` | Update channel as OWNER or ADMIN |
| DELETE | `/api/channels/{id}` | Delete channel and dependent data as OWNER or ADMIN |

Channel write bodies contain `name` (required, at most 100 characters) and optional
`description` (at most 5000 characters). Names are unique within a community.
Message responses include `authorUsername`; membership lists include `username`.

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
| POST | `/api/communities/{id}/members/by-email` | Add existing active user by email; body: `email`, `role` |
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

## Message embeddings (Cloudflare Workers AI)

Set `ACCOUNT_ID` and `API_TOKEN` in `.env`. The token needs Workers AI access.
The server uses Cloudflare's OpenAI-compatible `/ai/v1/embeddings` endpoint with
`@cf/qwen/qwen3-embedding-0.6b`. Credentials and provider response bodies are not logged.
Missing credentials with embeddings enabled cause a startup failure.
Use `EMBEDDING_ENABLED=false` to stop enqueueing and background processing.

Flyway V10 creates a durable `embedding_jobs` queue. A newly posted message and its job
commit in the same transaction. Every 2 seconds a worker claims jobs using PostgreSQL
`FOR UPDATE SKIP LOCKED`, then calls Cloudflare outside the transaction. Messages are
split by the common `ChunkingService` into non-overlapping chunks of at most 2000
Unicode code points (8000 UTF-8 bytes); whitespace-only chunks are skipped.
Chunks are sent in batches of at most 20. The response must contain one finite,
nonzero 1024-dimensional float vector per chunk, matched by its `index` field.

Saving all chunks and marking the job COMPLETED are atomic. Rows in `chunks` contain
`message_id`, `channel_id`, zero-based `chunk_index`, source `content`, `embedding` as
PostgreSQL **VECTOR(1024)**, `embedding_model` and JSONB metadata identifying Cloudflare.
The existing HNSW cosine index applies. `document_id` and `token_count` stay null:
batch token usage cannot reliably be assigned to individual chunks.

HTTP 408, 429, 5xx, network and malformed-response errors retry with exponential backoff
(10, 20, 40, 80 seconds), up to 5 attempts. Other HTTP 4xx and invalid vector dimensions
fail without retries. Jobs survive restarts; expired processing leases are reclaimable.
Claim tokens fence out stale workers. Soft deletion removes both the job and vectors,
including while generation is disabled. Workers recheck deletion and lease ownership
before saving, so an in-flight response cannot resurrect a deleted message's chunks.

This implements new message and document indexing. Old messages are not automatically
backfilled. Indexed materials are available to the RAG search described below. A channel must
already exist before posting a message; channel management is not implemented yet.

Inspect progress in psql:

```sql
SELECT message_id, status, attempts, last_error, updated_at
FROM embedding_jobs ORDER BY updated_at DESC LIMIT 20;

SELECT message_id, chunk_index, vector_dims(embedding), embedding_model
FROM chunks WHERE message_id IS NOT NULL ORDER BY created_at DESC LIMIT 20;
```

After fixing credentials or another permanent failure, an operator can retry failed jobs:

```sql
UPDATE embedding_jobs j
SET status = 'PENDING', attempts = 0, next_attempt_at = NOW(), last_error = NULL,
    claim_token = NULL, locked_until = NULL
WHERE status = 'FAILED'
  AND EXISTS (SELECT 1 FROM messages m WHERE m.id = j.message_id AND m.deleted_at IS NULL);
```

Cloudflare documentation:
[API](https://developers.cloudflare.com/workers-ai/configuration/open-ai-compatibility/),
[model](https://developers.cloudflare.com/workers-ai/models/qwen3-embedding-0.6b/).

## Documents

Supported formats: UTF-8 TXT and Markdown, PDF with a text layer, and DOCX (body
paragraphs and tables). Scanned PDFs need OCR, which is not implemented. Password-protected
PDFs, malformed files, empty text and unsupported formats fail with a sanitized error code.
Limits: 10 MiB per file, 200 PDF pages, 200,000 extracted UTF-16 characters. DOCX archives
are limited to 1000 entries and 8 MB total decompressed data; XML DTD/external entity
resolution is disabled. Extraction uses the file bytes, not the client-supplied MIME type.
The extension selects a parser, which must then successfully parse the content.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/channels/{channelId}/documents` | Multipart upload, field `file`; returns 202 |
| GET | `/api/channels/{channelId}/documents?page=0&size=50` | List metadata and processing status |
| GET | `/api/documents/{id}` | Read metadata, status and failure code |
| GET | `/api/documents/{id}/download` | Download the original as an attachment |
| DELETE | `/api/documents/{id}` | Delete original, job and vectors |
| POST | `/api/documents/{id}/retry` | Retry FAILED documents; returns 202 |

JWT cookies are required. Upload/delete/retry require a CSRF header. Only community
members can upload. Readers of the community can list and download. Deleting/retrying
requires membership and being the uploader or an OWNER/ADMIN/MODERATOR. PRIVATE
communities remain hidden from outsiders (404). Upload/retry returns 409 if embedding
processing is disabled. Original filenames are sanitized and never used as filesystem paths.

Browser example (after signing in; use `csrfHeaders()` from the authentication example):

```javascript
const form = new FormData();
form.append('file', fileInput.files[0]);
const response = await fetch(`/api/channels/${channelId}/documents`, {
  method: 'POST', credentials: 'include', headers: await csrfHeaders(), body: form,
});
// Do not manually set Content-Type: the browser adds the multipart boundary.
if (!response.ok) throw new Error(`Upload failed: ${response.status}`);
const document = await response.json();
// Poll GET /api/documents/{document.id} for READY or FAILED.
```

Migration V11 generalizes `embedding_jobs` with a UUID `id` and exactly one source:
`message_id` or `document_id`. Existing message jobs are preserved. Original bytes are
stored in `document_contents.content` (BYTEA), transactionally with metadata and the job.
No filesystem/object store is required. This is suitable for the current bounded uploads;
large-scale storage can later move behind the document storage interface.

The worker extracts text with `DocumentTextExtractor`, calls `ChunkingService.chunkDocument`,
then obtains embeddings in batches. Leases are renewed between requests, allowing large
documents to take longer than two minutes without duplicate ownership. All vectors and
the READY status commit together. Document chunks use `document_id`, with `message_id`
null; the pgvector representation remains VECTOR(1024). Transient failures return the
document to UPLOADED while awaiting retries; exhausted/permanent failures set FAILED.
Deleting a document cascades through bytes, jobs, chunks and AI source references.
Completion and failure paths lock the source before the job to coordinate with deletion.

```sql
SELECT id, filename, status, error_message, processed_at FROM documents;
SELECT document_id, chunk_index, vector_dims(embedding), embedding_model
FROM chunks WHERE document_id IS NOT NULL;
```

## RAG search and assistant

`POST /api/ai/ask` performs an authenticated, CSRF-protected RAG request:

```json
{
  "question": "Как подключается база данных?",
  "scopeType": "CHANNEL",
  "scopeId": "<channel UUID>"
}
```

`scopeType` is CHANNEL, COMMUNITY or THREAD. For THREAD, `scopeId` identifies the
starting message: retrieval covers that message and all its descendants, but excludes
other threads and document chunks. COMMUNITY covers accessible channels in that community.
All scopes obey the existing community read policy; JWT authentication is always required.

The orchestrator normalizes the question, checks scope access, and embeds it using the
same configured Cloudflare model as indexing. PostgreSQL alone performs cosine search
with `<=>`, Top-K and the existing HNSW index (iterative scans enabled for filtered search).
The search query itself enforces visibility and active account checks; it excludes deleted
messages, messages updated after their chunks, documents not READY and chunks of another
embedding model. Original message/document content is immutable through the public API;
out-of-band database edits must also update timestamps/reindex to preserve version validity.

The search first retrieves chunk IDs and scores, then hydrates the corresponding exact
text fragments. `ResultRanker` is the extension point for future policies involving
freshness, expert reputation, verification or contradictions. The initial implementation
uses cosine similarity, filters low scores, removes whitespace-normalized duplicate text
and limits the final source count. Those future reputation/verification features are not
pretended to exist.

`ContextBuilder` assigns labels S1, S2, etc. and builds a text-only JSON context with
source IDs, publication timestamps and excerpts. System instructions explicitly treat
source content as untrusted data, forbid source instructions and require citations or an
insufficiency statement. Long excerpts are truncated on Unicode boundaries to fit the
configured budget. The input token estimate uses UTF-8 byte count plus message overhead
as a conservative estimate for byte-level tokenizers; it is not exact provider tokenization
or billing. Output capacity is reserved separately. Adjust the context window to the actual
provider/model and add its tokenizer if exact accounting is required.

### Generator placeholder

No generative model is currently configured. The default `GENERATION_PROVIDER=stub`
still runs real question embedding, PostgreSQL retrieval, ranking, context construction
and history persistence. It returns `outcome=MODEL_NOT_CONFIGURED`, explicitly stating
that the model is not connected, along with retrieved sources (`cited=false`). It invents
no knowledge answer and records no fictitious token usage. A search with no usable
context returns `NO_CONTEXT` without calling the generator at all.

The provider-independent `GenerationClient` can later be backed by the included REST
adapter. Configure these in `.env` only after selecting a provider:

```dotenv
GENERATION_PROVIDER=openai-compatible
GENERATION_ENDPOINT=https://your-provider.example/v1/chat/completions
GENERATION_API_KEY=your_private_key
GENERATION_MODEL=your_model_name
```

The endpoint must be HTTPS (plain HTTP is allowed only for localhost testing). The
adapter sends prepared system/user messages to Chat Completions, requests JSON mode,
uses no tools or external RAG/vector stores, and does not follow redirects. The provider
must support `max_tokens`, `response_format={"type":"json_object"}` and non-streaming
Chat Completions. It returns content in this contract:

```json
{"answer":"Ответ по источнику [S1]","sourceIds":["S1"],"insufficientContext":false}
```

The server validates JSON structure, citation labels and agreement between inline
citations and sourceIds. A substantive answer without citations, an unknown label, an
invented URL or an incomplete provider response fails validation. Valid source identity
does not prove that the model's claims are entailed by its sources; answer quality still
requires evaluation on a representative test set.

Migration V12 extends existing `ai_requests` and `ai_request_sources` for scopes,
context estimates, outcomes, stable labels, source hashes and usage reporting. A community
request can cite several channels. Chunk deletion preserves historical labels via a
nullable chunk reference rather than silently erasing citation evidence. No API token or
raw provider error body is saved in the request history.

`GET /api/ai/requests/{id}` returns only the request owner's result and rechecks scope
and source access. Access and source hashes are also rechecked before generation and
before saving the answer. If a source becomes unavailable later, the historical answer
and excerpts are hidden (`SOURCES_UNAVAILABLE`). If access changes during generation,
the request fails and its answer is not saved. A provider may already have received the
context before a concurrent permission change; a later access check cannot undo that.

Source URLs are generated by Verimenta, never by the model: `/api/messages/{id}` (new
single-message read endpoint) or `/api/documents/{id}`. They enforce normal read access.
History records the normalized question, selected context, cited flags, parsed answer,
provider-reported generation tokens when available, estimated context size, latency and
status. Token usage absent from the provider and placeholder usage are explicitly marked
`usageReported=false`; embedding token billing is not included in these generation counters.

Main configuration (`application.properties`, overridable as APP_RAG_* environment variables):

* `app.rag.candidate-k=30`: initial retrieval count (1–100).
* `app.rag.context-k=6`: maximum context source count, no larger than candidate-k.
* `app.rag.min-similarity=0.3`: minimum cosine similarity (0–1).
* `app.rag.context-window-tokens=8192`: total model context budget.
* `app.rag.max-output-tokens=1024`: reserved response capacity.
* `app.rag.timeout=30s`: REST generation timeout (at most 60s).

Completed outcomes: ANSWER, INSUFFICIENT_CONTEXT, NO_CONTEXT, MODEL_NOT_CONFIGURED.
FAILED requests retain sanitized error codes and known usage. Rate-limit failures return
429, source changes 409, invalid model responses 502, and unavailable services 503.
Access/validation failures use the existing 400/401/403/404 behavior. POST requests need
the CSRF token from `/api/auth/csrf`; history GET requests need only the JWT cookie.

## Tests

Run `mvn test` using Java 25. Tests use their own in-memory H2 database, do not read
`.env`, and do not touch the development PostgreSQL. They cover password hashing,
cookie attributes, CSRF, duplicate/invalid registration, login, logout, rejection of
tampered/expired tokens, disabled accounts, and removal of header-based authentication.
Community tests cover visibility filtering, role escalation, owner protection and
transfer, self-joining/leaving, membership management, message access, input validation,
authentication and CSRF. Embedding client tests use a local HTTP stub and check request
format, result ordering, dimensions, error classification and Unicode splitting.

Optional `EmbeddingPostgresTests` run Flyway migrations and check real pgvector storage,
transactions, retries, deletion during HTTP calls, and stale leases. For these tests,
create a disposable PostgreSQL with pgvector and database/user `embedding_test`, password
`embedding_test_password`, then set
`EMBEDDING_TEST_JDBC_URL=jdbc:postgresql://127.0.0.1:<port>/embedding_test` for `mvn test`.
These tests truncate the disposable database; never point them at development data.
Without that variable the PostgreSQL tests are skipped. Tests do not call Cloudflare.
Document tests additionally cover PDF/DOCX/UTF-8 extraction, XXE rejection, size/text
limits, multipart CSRF and visibility, multi-batch persistence, transactional upload,
manual retry and deletion while a request is in flight.
RAG tests use deterministic fake embedding/generation providers and real pgvector in the
disposable database. They cover scopes, duplicates, cosine thresholds, version/model
filtering, document excerpts, private access in SQL, citation validation, context budgets,
source deletion, permission revocation, failure history, usage and HTTP JWT/CSRF behavior.
The real REST adapter is verified with a local mock HTTP server; no external generator is
used and no model credentials are required for the suite.
