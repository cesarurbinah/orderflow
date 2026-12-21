CREATE TABLE product (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku VARCHAR(50) NOT NULL UNIQUE,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(1000),
    price_amount NUMERIC(19, 4) NOT NULL CHECK (price_amount >= 0),
    price_currency VARCHAR(3) NOT NULL,
    category_id BIGINT NOT NULL REFERENCES category (id),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_product_category_id ON product (category_id);
