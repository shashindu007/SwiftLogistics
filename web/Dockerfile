# Step 1: build the website. This container is thrown away after the build.
FROM node:24-alpine AS website
WORKDIR /project/web
# First only the list of the libraries. So Docker downloads them again only when this list changes.
COPY web/package.json web/package-lock.json ./
RUN npm ci
# The build creates the types from the contract.
COPY contracts/openapi.yaml /project/contracts/
COPY web ./
RUN npm run build

# Step 2: Caddy with the finished files.
FROM caddy:2.11.9-alpine
COPY web/Caddyfile /etc/caddy/Caddyfile
COPY --from=website /project/web/dist /srv
