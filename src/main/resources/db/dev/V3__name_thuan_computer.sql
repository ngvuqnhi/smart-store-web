-- NVT and Thuan Computer are the same source, confirmed by the project owner.
-- Keep the original supplier ID and offer references; do not edit applied V2.
UPDATE serving.suppliers
SET name = 'Thuận Computer', updated_at = now()
WHERE id = 'nvt';
