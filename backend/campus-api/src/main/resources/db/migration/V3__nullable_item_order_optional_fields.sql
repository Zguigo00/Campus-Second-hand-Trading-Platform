-- Allow optional college and pickup point on items and orders for frictionless campus listing

ALTER TABLE items
    MODIFY COLUMN college_id BIGINT NULL,
    MODIFY COLUMN pickup_point_id BIGINT NULL;

ALTER TABLE orders
    MODIFY COLUMN pickup_point_id BIGINT NULL;
