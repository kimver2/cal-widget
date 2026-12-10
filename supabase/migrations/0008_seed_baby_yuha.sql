-- Migration 0008: Add gender to baby_profiles and seed default profile '신유하' (2026-02-11, female)

alter table public.baby_profiles
  add column if not exists gender text not null default 'female'
  check (gender in ('female', 'male', 'unknown'));

insert into public.baby_profiles (name, birth_date, gender)
select '신유하', date '2026-02-11', 'female'
where not exists (
  select 1 from public.baby_profiles where deleted_at is null
);
