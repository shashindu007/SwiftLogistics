#!/bin/bash
# Creates one database and one user for each service. A service cannot open the other database.
set -e

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" \
  -v orders_password="$ORDERS_DB_PASSWORD" \
  -v integration_password="$INTEGRATION_DB_PASSWORD" <<'SQL'
CREATE ROLE orders_app LOGIN PASSWORD :'orders_password';
CREATE ROLE integration_app LOGIN PASSWORD :'integration_password';

CREATE DATABASE orders OWNER orders_app;
CREATE DATABASE integration OWNER integration_app;

-- PostgreSQL lets every user connect to every database until this is removed.
REVOKE CONNECT, TEMPORARY ON DATABASE orders FROM PUBLIC;
REVOKE CONNECT, TEMPORARY ON DATABASE integration FROM PUBLIC;
REVOKE CONNECT, TEMPORARY ON DATABASE postgres FROM PUBLIC;
SQL
