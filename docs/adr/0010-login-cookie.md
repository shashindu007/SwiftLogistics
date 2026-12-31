# 10. Keep the login in a signed cookie

## Problem

The browser must prove who the user is on every request. More than one copy of `order-service` can run, so the login cannot live in the memory of one copy.

## Decision

After the login, the browser gets a cookie with a signed token (JWT). The token has the user id, the role and an end time, and it is valid for 1 hour. The service only checks the signature and needs no session table.

The cookie is:

- `HttpOnly`: scripts in the page cannot read it
- `Secure`: it is sent only over HTTPS
- `SameSite=Strict`: another website cannot use it, so no extra CSRF token is needed

## Other options

- **Token in the browser's local storage:** any script in the page can steal it.
- **Session table in the database:** a logout works at once everywhere, but every request needs one more query.

## Result

- Every copy of the service can answer every request.
- Logout deletes the cookie in the browser. A token that somebody copied before still works until its end time. A short lifetime of 1 hour keeps this risk small.
- A change of role takes effect at the next login.
