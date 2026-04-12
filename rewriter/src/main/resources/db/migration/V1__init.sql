create extension if not exists "pgcrypto";

create table policies (
                          id uuid primary key default gen_random_uuid(),
                          policy_id varchar(255) not null unique,
                          version integer not null,
                          process_id varchar(255) not null,
                          gateway_id varchar(255) not null,
                          policy_json jsonb not null,
                          created_at timestamptz not null default now()
);

create table processes (
                           id uuid primary key default gen_random_uuid(),
                           process_key varchar(255) not null unique,
                           name varchar(255) not null,
                           original_bpmn_xml text not null,
                           rewritten_bpmn_xml text,
                           user_task_id varchar(255) not null,
                           policy_id varchar(255),
                           status varchar(50) not null default 'DRAFT',
                           created_at timestamptz not null default now(),
                           updated_at timestamptz not null default now()
);