create table refunds (
    id            bigint generated always as identity primary key,
    order_id      bigint       not null references orders (id),
    amount_cents  int          not null check (amount_cents > 0),
    reason        varchar(500) not null,
    status        varchar(20)  not null default 'PENDING' check (status in ('PENDING', 'APPROVED', 'DENIED')),
    requested_by  bigint       not null references users (id),
    decided_by    bigint       references users (id),
    decision_note varchar(500),
    created_at    timestamptz  not null default now(),
    updated_at    timestamptz  not null default now(),
    decided_at    timestamptz,
    -- A decision always records who and when; a pending refund has neither
    check ((status = 'PENDING') = (decided_by is null and decided_at is null)),
    -- Nobody decides their own refund (the service checks too)
    check (decided_by is null or decided_by <> requested_by)
);

-- At most one pending refund per order
create unique index refunds_one_pending_per_order on refunds (order_id) where status = 'PENDING';
create index refunds_order_idx on refunds (order_id);
create index refunds_status_created_idx on refunds (status, created_at desc);

-- Append-only audit trail
create table refund_events (
    id         bigint generated always as identity primary key,
    refund_id  bigint      not null references refunds (id),
    event_type varchar(20) not null check (event_type in ('REQUESTED', 'APPROVED', 'DENIED')),
    actor_id   bigint      not null references users (id),
    note       varchar(500),
    created_at timestamptz not null default now()
);

create index refund_events_refund_idx on refund_events (refund_id);
