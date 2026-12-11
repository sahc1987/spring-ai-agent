-- Demo orders (all fictional). Dates are relative to today, so the late set stays the same.
-- ponytail: this timestamp changes the checksum, so Flyway re-runs the seed on every start
-- and resets the 200 demo orders. Cost: one flyway_schema_history row per start; harmless locally,
-- move the reset to a startup job if the history ever matters. Run at: ${flyway:timestamp}
--
-- Late (26): every 8th order plus ORD-1042, IN_TRANSIT with an expected date in the past.
-- The rest by i % 10: 0-4 DELIVERED, 5-6 IN_TRANSIT, 7 SHIPPED, 8 CREATED, 9 CANCELLED.
insert into orders (order_number, customer_name, carrier, tracking_number, status, total_cents,
                    expected_delivery_date, delivered_at)
select 'ORD-' || (1000 + i),
       (array['Ana', 'Luis', 'Marta', 'Jorge', 'Lucía', 'Pedro', 'Sofía', 'Diego', 'Elena', 'Raúl'])[i % 10 + 1]
           || ' ' ||
       (array['Torres', 'Gómez', 'Ruiz', 'Díaz', 'Moreno', 'Castro', 'Ortega', 'Vega'])[i % 8 + 1],
       (array['UPS', 'FedEx', 'DHL', 'USPS'])[i % 4 + 1],
       case when kind in ('CREATED', 'CANCELLED') then null else 'TRK' || lpad((i * 7919 % 1000000)::text, 9, '0') end,
       case kind when 'LATE' then 'IN_TRANSIT' else kind end,
       1500 + (i * 3731 % 20000),
       case kind
           when 'LATE'      then current_date - (i % 7 + 1)
           when 'DELIVERED' then current_date - (i % 30 + 2)
           when 'CANCELLED' then current_date - (i % 20 + 1)
           else current_date + (i % 6 + 1)
       end,
       case when kind = 'DELIVERED' then (current_date - (i % 30 + 3))::timestamptz end
from (
    select i,
           case
               when i % 8 = 0 or i = 42 then 'LATE'
               when i % 10 < 5 then 'DELIVERED'
               when i % 10 < 7 then 'IN_TRANSIT'
               when i % 10 = 7 then 'SHIPPED'
               when i % 10 = 8 then 'CREATED'
               else 'CANCELLED'
           end as kind
    from generate_series(1, 200) as i
) s
on conflict (order_number) do update set
    customer_name = excluded.customer_name,
    carrier = excluded.carrier,
    tracking_number = excluded.tracking_number,
    status = excluded.status,
    total_cents = excluded.total_cents,
    expected_delivery_date = excluded.expected_delivery_date,
    delivered_at = excluded.delivered_at,
    updated_at = now();

-- Demo refunds, one per state, only when there are none yet (refunds made in the demo survive restarts).
-- ORD-1042 is left free so "refund ORD-1042" can be tried. Every total is at least 15.00, so 10.00 always fits.
with demo (order_number, status, reason, note) as (
    values ('ORD-1010', 'PENDING',  'Package arrived damaged', null),
           ('ORD-1020', 'APPROVED', 'Item missing from the box', 'Confirmed with the carrier'),
           ('ORD-1030', 'DENIED',   'Customer changed their mind', 'Outside the return window')
), people as (
    select (select id from users where username = 'employee') as employee,
           (select id from users where username = 'manager') as manager
), inserted as (
    insert into refunds (order_id, amount_cents, reason, status, requested_by, decided_by, decision_note, decided_at)
    select o.id, 1000, d.reason, d.status, p.employee,
           case when d.status = 'PENDING' then null else p.manager end,
           d.note,
           case when d.status = 'PENDING' then null else now() end
    from demo d join orders o using (order_number) cross join people p
    where not exists (select 1 from refunds)
    returning id, status, requested_by, decided_by, decision_note
)
insert into refund_events (refund_id, event_type, actor_id, note)
select id, 'REQUESTED', requested_by, null from inserted
union all
select id, status, decided_by, decision_note from inserted where status <> 'PENDING';
