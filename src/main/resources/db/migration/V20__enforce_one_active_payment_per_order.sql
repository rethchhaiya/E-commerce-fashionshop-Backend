DO $$
DECLARE
    violating_orders TEXT;
BEGIN
    SELECT string_agg(order_id::text, ', ' ORDER BY order_id)
      INTO violating_orders
      FROM (
          SELECT order_id
            FROM payments
           WHERE status IN ('pending', 'paid')
           GROUP BY order_id
          HAVING COUNT(*) > 1
      ) duplicates;

    IF violating_orders IS NOT NULL THEN
        RAISE EXCEPTION 'Cannot enforce one active payment per order; orders with multiple pending/paid payments: %', violating_orders;
    END IF;
END $$;

CREATE UNIQUE INDEX ux_payments_one_active_per_order
    ON payments (order_id)
    WHERE status IN ('pending', 'paid');
