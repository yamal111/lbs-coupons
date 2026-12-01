\getenv app_password DB_PASSWORD
CREATE ROLE coupons LOGIN PASSWORD :'app_password';
GRANT CONNECT ON DATABASE coupons TO coupons;
GRANT USAGE, CREATE ON SCHEMA public TO coupons;
CREATE EXTENSION IF NOT EXISTS postgis;
