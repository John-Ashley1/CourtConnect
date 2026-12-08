-- CourtConnect: hardening/data-integrity (PostgreSQL)
--
-- Brings an EXISTING database in line with the entity constraints. A fresh database gets all of this from
-- Hibernate (spring.jpa.hibernate.ddl-auto=update creates tables with their checks); "update" does not add checks
-- or change column lengths on tables that already exist, so run this once on such a database:
--
--   psql "$DB_URL" -f docs/sql/hardening.sql        (or paste it into the Supabase SQL editor)
--
-- Safe to run more than once. Nothing is deleted. A check constraint is added NOT VALID (new and changed rows
-- must pass straight away) and then validated; if an old row breaks the rule, the script reports it with a
-- NOTICE and leaves the constraint NOT VALID instead of failing, so the bad rows can be fixed and the script re-run.
-- Find them with the queries at the end.

-- 1. Column lengths (match User.java). Skipped with a NOTICE if an existing value is too long.
do $$
begin
  alter table app_user
    alter column full_name     type varchar(100),
    alter column email         type varchar(254),
    alter column password_hash type varchar(100),
    alter column role          type varchar(20);
exception when string_data_right_truncation then
  raise notice 'app_user: some values are longer than the new limits; lengths not changed';
end $$;

-- 2. Unique values that already exist in the entities (created by Hibernate on new databases).
--    Emails are stored lower-case by the app; the index makes "A@x.com" and "a@x.com" one account in the database too.
do $$
begin
  if not exists (select 1 from pg_indexes where indexname = 'ux_app_user_email_lower') then
    create unique index ux_app_user_email_lower on app_user (lower(email));
  end if;
exception when unique_violation then
  raise notice 'app_user: two accounts differ only in email case; unique index not created';
end $$;

--    Added only when no unique index on exactly those columns exists yet (Hibernate names its own uk_xxxx).
create or replace function pg_temp.add_unique(tbl text, cname text, cols text[]) returns void language plpgsql as $$
begin
  if exists (
    select 1 from pg_index i
    where i.indrelid = tbl::regclass and i.indisunique
      and (select array_agg(a.attname::text order by a.attname) from pg_attribute a
           where a.attrelid = i.indrelid and a.attnum = any(i.indkey)) = (select array_agg(c order by c) from unnest(cols) c)
  ) then return; end if;
  execute format('alter table %I add constraint %I unique (%s)', tbl, cname, array_to_string(cols, ', '));
exception when unique_violation then
  raise notice '%: duplicate % values exist, % not created', tbl, array_to_string(cols, '/'), cname;
end $$;

select pg_temp.add_unique('app_user',    'uk_app_user_email',             array['email']);
select pg_temp.add_unique('booking',     'uk_booking_qr_code',            array['qr_code']);
select pg_temp.add_unique('payment',     'uk_payment_provider_reference', array['provider_reference']);
select pg_temp.add_unique('time_slot',   'uk_time_slot_court_date_start', array['court_id', 'slot_date', 'start_time']);
select pg_temp.add_unique('court_hours', 'uk_court_hours_court_day',      array['court_id', 'day_of_week']);

-- 3. Check constraints (same names and rules as the @Check annotations).
create or replace function pg_temp.add_check(tbl text, cname text, rule text) returns void language plpgsql as $$
begin
  if not exists (select 1 from pg_constraint where conname = cname) then
    execute format('alter table %I add constraint %I check (%s) not valid', tbl, cname, rule);
  end if;
  begin
    execute format('alter table %I validate constraint %I', tbl, cname);
  exception when check_violation then
    raise notice '%: existing rows break %, left NOT VALID (new rows are still checked)', tbl, cname;
  end;
end $$;

select pg_temp.add_check('court',       'ck_court_values',    'rental_rate > 0 and slot_minutes in (30, 60, 90, 120) and payment_hold_minutes between 5 and 60');
select pg_temp.add_check('court_hours', 'ck_court_hours_day', 'day_of_week between 0 and 6');
select pg_temp.add_check('booking',     'ck_booking_values',  'total_fee >= 0 and hours > 0 and end_time <> start_time');
select pg_temp.add_check('booking',     'ck_booking_status',  $r$status in ('PENDING','CONFIRMED','CANCELLED','EXPIRED')$r$);
select pg_temp.add_check('time_slot',   'ck_time_slot_times', 'end_time <> start_time');
select pg_temp.add_check('time_slot',   'ck_time_slot_status', $r$status in ('AVAILABLE','PENDING','BOOKED','BLOCKED')$r$);
select pg_temp.add_check('time_slot',   'ck_time_slot_holder', $r$(status in ('PENDING','BOOKED')) = (booking_id is not null)$r$);
select pg_temp.add_check('payment',     'ck_payment_amount',  'amount > 0');
select pg_temp.add_check('payment',     'ck_payment_status',  $r$status in ('PENDING','PAID','FAILED','REFUND_DUE','REFUNDED')$r$);
select pg_temp.add_check('app_user',    'ck_app_user_role',   $r$role in ('PLAYER','FACILITY_ADMIN','SYSTEM_ADMIN')$r$);

-- 4. Indexes behind the paged lists (newest first / soonest first). Most exist already from the entities.
create index if not exists idx_booking_player        on booking (player_id);
create index if not exists idx_booking_court_date    on booking (court_id, slot_date);
create index if not exists idx_payment_booking       on payment (booking_id);
create index if not exists idx_notification_user     on notification (user_id, sent_at);
create index if not exists idx_notification_unread   on notification (user_id, sent_at) where read_at is null;

-- 5. History is never deleted with a court. Courts are soft-deleted (court.removed = true) by the app; this makes sure
--    no foreign key cascades a delete from court to booking, or from booking to payment, if one was ever added by hand.
do $$
declare r record;
begin
  for r in
    select c.conname, c.conrelid::regclass as tbl
    from pg_constraint c
    where c.contype = 'f' and c.confdeltype = 'c'                       -- ON DELETE CASCADE
      and c.conrelid::regclass::text in ('booking', 'payment', 'time_slot')
  loop
    raise notice '% has ON DELETE CASCADE (%): review it, history should not be deleted', r.tbl, r.conname;
  end loop;
end $$;

-- Finding rows that break a rule (run by hand if a NOTICE above mentions one):
--   select id, rental_rate, slot_minutes, payment_hold_minutes from court
--     where not (rental_rate > 0 and slot_minutes in (30,60,90,120) and payment_hold_minutes between 5 and 60);
--   select id, total_fee, hours, start_time, end_time from booking
--     where not (total_fee >= 0 and hours > 0 and end_time <> start_time);
--   select id, amount from payment where not (amount > 0);
--   select lower(email), count(*) from app_user group by lower(email) having count(*) > 1;
