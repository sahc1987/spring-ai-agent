create table orders (
    id                     bigint generated always as identity primary key,
    order_number           varchar(20)  not null unique check (order_number ~ '^ORD-[0-9]{4,6}$'),
    customer_name          varchar(100) not null,
    carrier                varchar(30)  not null,
    tracking_number        varchar(40),
    status                 varchar(20)  not null
        check (status in ('CREATED', 'SHIPPED', 'IN_TRANSIT', 'DELIVERED', 'CANCELLED')),
    total_cents            int          not null check (total_cents > 0),
    expected_delivery_date date         not null,
    delivered_at           timestamptz,
    created_at             timestamptz  not null default now(),
    updated_at             timestamptz  not null default now(),
    check ((status = 'DELIVERED') = (delivered_at is not null))
);

-- Late-orders query filters on status and expected date
create index orders_status_expected_idx on orders (status, expected_delivery_date);
