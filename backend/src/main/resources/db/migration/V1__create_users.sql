create table users (
    id            bigint generated always as identity primary key,
    username      varchar(50)  not null unique,
    password_hash varchar(100) not null,
    role          varchar(20)  not null check (role in ('EMPLOYEE', 'MANAGER')),
    display_name  varchar(100) not null,
    created_at    timestamptz  not null default now(),
    updated_at    timestamptz  not null default now()
);

-- Demo users (passwords in README): employee / employee123, manager / manager123
insert into users (username, password_hash, role, display_name) values
    ('employee', '$2b$12$82L4Kl8F.43PwMPiMkRoz.pfs/u/H7fUOjcbFGz1RJigTN2Qem6sq', 'EMPLOYEE', 'Demo Employee'),
    ('manager',  '$2b$12$fA3zFfhlrsITCrmpfpbhCejdH9QcbrWBqbfGIWu7Pp7rOz62LyxqC', 'MANAGER',  'Demo Manager');
