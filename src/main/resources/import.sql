-- Sample data for dev and test only (see application.properties); never loaded in production.
INSERT INTO store(id, name, quantityProductsInStock) VALUES (1, 'TONSTAD', 10);
INSERT INTO store(id, name, quantityProductsInStock) VALUES (2, 'KALLAX', 5);
INSERT INTO store(id, name, quantityProductsInStock) VALUES (3, 'BESTÅ', 3);
ALTER SEQUENCE store_seq RESTART WITH 4;

INSERT INTO product(id, name, stock) VALUES (1, 'TONSTAD', 10);
INSERT INTO product(id, name, stock) VALUES (2, 'KALLAX', 5);
INSERT INTO product(id, name, stock) VALUES (3, 'BESTÅ', 3);
ALTER SEQUENCE product_seq RESTART WITH 4;

INSERT INTO warehouse(id, businessUnitCode, location, capacity, stock, createdAt, archivedAt) 
VALUES (1, 'MWH.001', 'ZWOLLE-001', 100, 10, '2024-07-01', null);
INSERT INTO warehouse(id, businessUnitCode, location, capacity, stock, createdAt, archivedAt)
VALUES (2, 'MWH.012', 'AMSTERDAM-001', 50, 5, '2023-07-01', null);
INSERT INTO warehouse(id, businessUnitCode, location, capacity, stock, createdAt, archivedAt)
VALUES (3, 'MWH.023', 'TILBURG-001', 30, 27, '2021-02-01', null);
ALTER SEQUENCE warehouse_seq RESTART WITH 4;

-- (The "one active warehouse per business unit code" index is created at start-up by
--  DatabaseSafetyNet, so it also exists in production, where this file is not loaded.)

-- Fulfilment: which warehouse (by business unit code) fulfils which product for which store
INSERT INTO fulfilment(id, store_id, product_id, warehouseBusinessUnitCode, createdAt) VALUES (1, 1, 1, 'MWH.001', '2024-08-01');
INSERT INTO fulfilment(id, store_id, product_id, warehouseBusinessUnitCode, createdAt) VALUES (2, 1, 2, 'MWH.001', '2024-08-01');
INSERT INTO fulfilment(id, store_id, product_id, warehouseBusinessUnitCode, createdAt) VALUES (3, 1, 1, 'MWH.012', '2024-08-01');
INSERT INTO fulfilment(id, store_id, product_id, warehouseBusinessUnitCode, createdAt) VALUES (4, 2, 2, 'MWH.012', '2024-08-01');
INSERT INTO fulfilment(id, store_id, product_id, warehouseBusinessUnitCode, createdAt) VALUES (5, 2, 3, 'MWH.012', '2024-08-01');
INSERT INTO fulfilment(id, store_id, product_id, warehouseBusinessUnitCode, createdAt) VALUES (6, 3, 3, 'MWH.023', '2024-08-01');
ALTER SEQUENCE fulfilment_seq RESTART WITH 7;
