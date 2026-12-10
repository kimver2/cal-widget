-- Migration 0009: Baby Care Extensions
-- 1) Add 'bath', 'growth', 'photo' categories to baby_logs
-- 2) Add growth measurements, new food / allergy reaction, and photo storage path columns
-- 3) Add storage.objects RLS policies for calendar-media/baby-photos/*

do $$
declare
  v_constraint_name text;
begin
  select c.conname
    into v_constraint_name
    from pg_constraint c
    join pg_class t on t.oid = c.conrelid
    join pg_namespace n on n.oid = t.relnamespace
   where n.nspname = 'public'
     and t.relname = 'baby_logs'
     and c.contype = 'c'
     and pg_get_constraintdef(c.oid) ilike '%category%';

  if v_constraint_name is not null then
    execute format('alter table public.baby_logs drop constraint %I', v_constraint_name);
  end if;
end $$;

alter table public.baby_logs
  add constraint baby_logs_category_check
  check (category in ('feed', 'food', 'sleep', 'diaper', 'temp', 'medicine', 'memo', 'bath', 'growth', 'photo'));

alter table public.baby_logs
  add column if not exists weight_kg numeric(5, 2) check (weight_kg is null or (weight_kg > 0 and weight_kg <= 50)),
  add column if not exists height_cm numeric(5, 1) check (height_cm is null or (height_cm > 0 and height_cm <= 200)),
  add column if not exists head_cm numeric(4, 1) check (head_cm is null or (head_cm > 0 and head_cm <= 80)),
  add column if not exists is_new_food boolean not null default false,
  add column if not exists allergy_reaction text check (allergy_reaction is null or allergy_reaction in ('none', 'mild', 'severe')),
  add column if not exists photo_storage_path text;

-- Storage RLS for baby-photos/* inside calendar-media bucket
drop policy if exists "Authenticated read baby photos" on storage.objects;
create policy "Authenticated read baby photos"
  on storage.objects for select
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and (storage.foldername(name))[1] = 'baby-photos'
    and position('..' in name) = 0
  );

drop policy if exists "Authenticated upload baby photos" on storage.objects;
create policy "Authenticated upload baby photos"
  on storage.objects for insert
  to authenticated
  with check (
    bucket_id = 'calendar-media'
    and (storage.foldername(name))[1] = 'baby-photos'
    and position('..' in name) = 0
  );

drop policy if exists "Authenticated update baby photos" on storage.objects;
create policy "Authenticated update baby photos"
  on storage.objects for update
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and (storage.foldername(name))[1] = 'baby-photos'
    and position('..' in name) = 0
  )
  with check (
    bucket_id = 'calendar-media'
    and (storage.foldername(name))[1] = 'baby-photos'
    and position('..' in name) = 0
  );

drop policy if exists "Authenticated delete baby photos" on storage.objects;
create policy "Authenticated delete baby photos"
  on storage.objects for delete
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and (storage.foldername(name))[1] = 'baby-photos'
    and position('..' in name) = 0
  );
