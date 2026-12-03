-- CourtConnect · Final increment · schema changes (PostgreSQL / Supabase)
-- The backend applies these on startup (spring.jpa.hibernate.ddl-auto=update and PaymentColumnsMigration).
-- This file documents them and is safe to run by hand in the Supabase SQL editor (idempotent).
-- Earlier changes: docs/sql/increment-2.sql, docs/sql/increment-3.sql (Xendit columns and refund tracking are there).

-- ---------------------------------------------------------------------------------------------
-- Module 1 · FR-028 QR check-in: when the facility verified the player's QR code, and who did it
-- ---------------------------------------------------------------------------------------------
alter table booking add column if not exists checked_in_at timestamptz;
alter table booking add column if not exists checked_in_by bigint references app_user(id);

-- ---------------------------------------------------------------------------------------------
-- Module 2 · FR-010 approximate locations: false when the address wasn't found by OpenStreetMap
-- Nominatim (or it was down) and the facility was saved at its city's centre / Cebu City instead.
-- Existing facilities were all found when they were saved, so they default to true.
-- ---------------------------------------------------------------------------------------------
alter table facility add column if not exists geocoded boolean not null default true;

-- ---------------------------------------------------------------------------------------------
-- Module 4 · FR-041 – FR-047 Find Players: open games posted by players, and requests to join them
-- ---------------------------------------------------------------------------------------------
create table if not exists open_game (
  id                bigserial primary key,
  creator_id        bigint not null references app_user(id),     -- the host (a player)
  title             varchar(60)  not null,
  sport_type        varchar(30)  not null,                       -- Basketball, Badminton, Volleyball, Pickleball, Tennis
  game_schedule     timestamptz  not null,                       -- start
  duration_minutes  integer      not null check (duration_minutes between 30 and 480),
  location          varchar(160) not null,
  max_players       integer      not null check (max_players between 2 and 30),   -- including the host
  skill_level       varchar(20)  not null,                       -- Any level, Beginner, Intermediate, Advanced (FR-047)
  status            varchar(10)  not null check (status in ('OPEN','FULL','CLOSED')),
  created_at        timestamptz  not null default now(),
  closed_at         timestamptz
);
create index if not exists idx_open_game_schedule on open_game(game_schedule);

create table if not exists join_request (
  id            bigserial primary key,
  game_id       bigint not null references open_game(id),
  player_id     bigint not null references app_user(id),
  status        varchar(10) not null check (status in ('PENDING','APPROVED','DECLINED')),
  requested_at  timestamptz not null default now(),
  responded_at  timestamptz,
  constraint uk_join_request_game_player unique (game_id, player_id)     -- one request per player per game
);
create index if not exists idx_join_request_player on join_request(player_id);

-- FR-043: the court a game is at (when the host picked one of CourtConnect's courts), so joined players get directions.
alter table open_game add column if not exists court_id bigint references court(id);
-- Link games posted before this column existed, using their "Facility · Court" label.
update open_game g set court_id = c.id
from court c join facility f on f.id = c.facility_id
where g.court_id is null and c.removed = false and g.location = f.name || ' · ' || c.court_name;
-- Older databases: replace leftover status checks from the first schema with the ones the app uses.
do $$ declare r record; begin
  for r in select conrelid::regclass as tbl, conname from pg_constraint
           where conrelid in ('public.join_request'::regclass, 'public.open_game'::regclass)
             and contype = 'c' and pg_get_constraintdef(oid) ilike '%status%'
             and conname not in ('ck_join_request_status', 'ck_open_game_status') loop
    execute format('alter table %s drop constraint %I', r.tbl, r.conname);
  end loop;
end $$;
do $$ begin alter table join_request add constraint ck_join_request_status check (status in ('PENDING','APPROVED','DECLINED'));
exception when duplicate_object then null; end $$;
do $$ begin alter table open_game add constraint ck_open_game_status check (status in ('OPEN','FULL','CLOSED'));
exception when duplicate_object then null; end $$;

-- ---------------------------------------------------------------------------------------------
-- Module 5 · FR-048 – FR-058 Notifications
-- FR-055: each browser's Firebase Cloud Messaging token, saved when the user allows notifications
-- ---------------------------------------------------------------------------------------------
create table if not exists push_token (
  id            bigserial primary key,
  user_id       bigint not null references app_user(id),
  token         varchar(512) not null unique,
  device        varchar(120),                         -- e.g. "Chrome on Android"; nothing else about the device is stored
  created_at    timestamptz not null default now(),
  last_seen_at  timestamptz not null default now()
);
create index if not exists idx_push_token_user on push_token(user_id);

-- FR-050: when the reminder before a confirmed booking was sent (once per booking)
alter table booking add column if not exists reminder_sent_at timestamptz;

-- ---------------------------------------------------------------------------------------------
-- Module 6 · FR-006 accounts: system administrators can deactivate an account (it can't sign in)
-- ---------------------------------------------------------------------------------------------
alter table app_user add column if not exists status varchar(12) not null default 'ACTIVE';
do $$ begin
  alter table app_user add constraint ck_app_user_status check (status in ('ACTIVE','DEACTIVATED'));
exception when duplicate_object then null; end $$;

-- FR-059: each booking's history – every status change (and notes such as check-in or refund), who made it and when
create table if not exists booking_event (
  id           bigserial primary key,
  booking_id   bigint not null references booking(id),
  from_status  varchar(12),                         -- null for the first event (booked)
  to_status    varchar(12) not null,
  actor_id     bigint references app_user(id),       -- null when CourtConnect itself did it (expiry)
  actor_role   varchar(20) not null,                 -- PLAYER, FACILITY_ADMIN, PAYMENT, SYSTEM
  note         varchar(300),
  created_at   timestamptz not null default now()
);
create index if not exists idx_booking_event_booking on booking_event(booking_id, created_at);
