-- Add free-text custom pickup_location to items and orders and backfill from legacy pickup_points

ALTER TABLE items
    ADD COLUMN pickup_location VARCHAR(100) NULL AFTER pickup_point_id;

ALTER TABLE orders
    ADD COLUMN pickup_location VARCHAR(100) NULL AFTER pickup_point_id;

UPDATE items i
    JOIN pickup_points p ON i.pickup_point_id = p.id
SET i.pickup_location = LEFT(p.name, 100)
WHERE i.pickup_location IS NULL
  AND i.pickup_point_id IS NOT NULL;

UPDATE orders o
    JOIN pickup_points p ON o.pickup_point_id = p.id
SET o.pickup_location = LEFT(p.name, 100)
WHERE o.pickup_location IS NULL
  AND o.pickup_point_id IS NOT NULL;
