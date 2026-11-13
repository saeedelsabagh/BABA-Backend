# Authentication and registration

## Current rules

- Roles: ADMIN and EMPLOYEE. Employees can use all existing business endpoints. Fine-grained business permissions are deliberately deferred.
- Only administrators can list/delete accounts or create/list/revoke invitation codes. Metrics are administrator-only.
- Invitation codes have no expiry but permit exactly ONE successful account creation. They create EMPLOYEE accounts only. Request-supplied roles are ignored.
- Codes use 32 random bytes. Only a SHA-256 digest is stored; the raw code is returned once at creation. Copy it before leaving the page.
- Registration locks the invitation row and creates the account/increments usage in one transaction. Concurrent registrations cannot both use it. Failed registration leaves it available.
- DELETE on a code revokes it; history is retained. A used code cannot be used again even after deleting its account.
- DELETE on a user physically deletes the app_users row, not a soft-delete flag. Existing JWTs stop working because every authenticated request checks that the user still exists. Business records are preserved.
- Administrators cannot delete their current account or the last administrator. Deletion of another administrator detaches code creator references without deleting code history.
- Passwords use BCrypt (cost 12). New passwords must be exactly 8 ASCII letters/digits, containing at least one letter and one digit. Existing accounts can still log in with their prior passwords until reset.
- Sessions expire exactly 7 days (604800 seconds) after login/registration by default. Reloading does not renew expiry. Logout invalidates ALL tokens for the account by incrementing its token version. No refresh tokens are issued.
- Browser authentication uses a persistent HttpOnly BABA_SESSION cookie (SameSite=Lax, Path=/api). JavaScript and localStorage do not store the JWT. The frontend restores the account through GET /api/auth/session and schedules logout at the original expiry. Deleted accounts and changed credentials still invalidate sessions immediately. Enable SESSION_COOKIE_SECURE=true with HTTPS in production; frontend and API should be on the same site.
- Login, registration, and administrator credential updates are limited to 10 attempts per minute per socket IP, shared across these endpoints. The limiter is process-local. For multiple instances, add a shared gateway limiter. Behind a proxy, configure trusted proxy handling; arbitrary forwarded headers are not trusted by this filter.
- Protected receipt images are fetched with the bearer token, including printing.

## First local startup

Use Java 21 and the Maven wrapper. Preserve your existing database settings.

Set JWT_SECRET to a Base64-encoded random secret of at least 32 bytes. To set it for the current PowerShell process without printing it:

    $jwtBytes = New-Object byte[] 32
    [System.Security.Cryptography.RandomNumberGenerator]::Fill($jwtBytes)
    $env:JWT_SECRET = [Convert]::ToBase64String($jwtBytes)

Persist this secret securely in your IDE/hosting environment. Changing it invalidates existing tokens. Never commit it.

Also set BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD in the run environment. The password must satisfy the eight-character letters-and-digits policy above. On the first startup only, these create the initial ADMIN. No public administrator registration exists. Remove the bootstrap password setting after initial setup. Existing administrator credentials are never overwritten.

The .env.example file documents names only. Spring Boot does not automatically load .env files: configure environment variables in the IDE, shell, Docker, or hosting platform.

With the existing DDL_AUTO=update setting, Hibernate creates app_users and registration_codes on startup. Review and back up the database before production schema changes; tests do not run against the real database. If you use DDL_AUTO=validate, create matching schema migrations before starting.

    ./mvnw.cmd spring-boot:run

Start the frontend with its usual VITE_API_URL, sign in as the bootstrap administrator, open Registration Codes, generate/copy a code, and provide it to one employee. The Users page supports permanent deletion.

Use HTTPS for production frontend and backend. Configure app.cors.allowed-origins to the exact frontend origin(s). The existing default permits http://localhost:5173. A generated JWT secret and administrator credentials are REQUIRED; there are no production defaults.

## API

- POST /api/auth/login: email, password -> token, tokenType, expiresIn, user
- POST /api/auth/register: name, email, password, code -> same response
- GET /api/auth/me
- POST /api/auth/logout -> 204
- POST /api/admin/registration-codes: label -> raw code and safe metadata
- GET /api/admin/registration-codes -> safe metadata only
- DELETE /api/admin/registration-codes/{id} -> 204 (revoke)
- GET /api/admin/users -> id, name, email, role; no password hashes
- DELETE /api/admin/users/{id} -> 204 (permanent deletion)
- PUT /api/admin/users/{id}/credentials: email, optional newPassword, currentPassword (acting administrator password). ADMIN only. Email is normalized and unique; role changes are not accepted. Every change invalidates all target sessions. Self-edits require a new login; blank newPassword changes only email. Password hashes are never returned.

Browser requests use credentials: include and X-BABA-Session: cookie. Login/register return user and expiresAt and set the session cookie; no JWT appears in their browser JSON response. GET /api/auth/session returns 204 for absent/expired sessions. GET /api/auth/csrf initializes the CSRF cookie and returns a token; all browser write requests include X-CSRF-TOKEN. CORS permits credentials only for configured frontend origins. Native clients retain Bearer support without cookie-based CSRF; browser cookie requests cannot bypass CSRF by adding a Bearer header. Missing/invalid protected sessions return 401; missing privileges or CSRF tokens return 403.

## Verification

    ./mvnw.cmd test

Tests use a temporary H2 database configured under src/test/resources. Test secrets and accounts are fixtures only. The suite exercises registration, role escalation rejection, one-use and concurrent redemption, rollback, revocation, account deletion and old-token rejection, logout, admin authorization, CORS, JWT expiration/signatures, and rate limiting. A deployment smoke test against MySQL is still required before production release.

## Local database isolation

The optional .env.baba.properties file contains BABA_DB_URL, BABA_DB_USERNAME, and BABA_DB_PASSWORD for this project only and is ignored by Git. These take precedence over generic DB_URL, DB_USERNAME, and DB_PASSWORD values, preventing another project's environment settings from selecting the wrong database. Deployment can set BABA_DB_* directly or use the existing DB_* variables. Keep the local file private; it is loaded relative to the backend working directory.

## Administrator-only customers

Customers can be marked adminOnly by an authenticated ADMIN. Existing customers default to public. EMPLOYEE cannot set or change the flag, including through direct HTTP requests. Automatically enabled Hibernate filters apply before query pagination/counting and to direct primary-key loads. They cover customers, invoices, invoice items, transactions (both customer and linked invoice), receipts, customer prices, stock return/waste entries, and invoice-linked inventory movements. The role parameter comes from the server SecurityContext, never from request fields. Private data also stays out of payment aggregates and searches. Only an administrator can make a private customer public again.
