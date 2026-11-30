-- =====================================================================
--  SmartBusiness – Configuration Supabase (à exécuter UNE fois)
--  Supabase > SQL Editor > New query > coller ce script > Run
--  (peut être relancé sans danger : il met à jour les fonctions)
-- =====================================================================

create extension if not exists pgcrypto with schema extensions;

-- ---------- TABLES ----------
-- Administrateurs de la page admin (comparés à l'e-mail du compte connecté)
create table if not exists public.admins (email text primary key);
insert into public.admins(email) values ('tyros.petros@gmail.com') on conflict do nothing;

-- Boutiques cloud (identifiant boutique + code à 4 chiffres haché)
create table if not exists public.shops (
  shop_id         text primary key,
  name            text not null default '',
  pin_hash        text not null,
  created_at      timestamptz not null default now(),
  license_until   timestamptz,
  failed_attempts int not null default 0,
  locked_until    timestamptz,
  last_sync       timestamptz
);

-- Téléphones (1 ligne par appareil : sert aussi au décompte des 7 jours d'essai)
create table if not exists public.devices (
  device_id        text primary key,
  first_seen       timestamptz not null default now(),
  license_until    timestamptz,
  shop_id          text references public.shops(shop_id) on delete set null,
  label            text,
  linked_at        timestamptz,
  last_seen        timestamptz default now(),
  key_fails        int not null default 0,
  key_locked_until timestamptz
);

-- Codes d'activation (5 caractères, sensibles à la casse)
create table if not exists public.activation_keys (
  key             text primary key,
  days            int not null default 30,
  note            text,
  created_at      timestamptz not null default now(),
  used_at         timestamptz,
  used_by_shop    text,
  used_by_device  text
);

-- Données des boutiques (ventes, produits, dépenses, dettes) – un enregistrement par ligne
create sequence if not exists public.records_seq;
create table if not exists public.records (
  shop_id  text not null references public.shops(shop_id) on delete cascade,
  kind     text not null,
  rec_id   bigint not null,
  upd      bigint not null,
  del      boolean not null default false,
  data     jsonb not null,
  seq      bigint not null default nextval('public.records_seq'),
  primary key (shop_id, kind, rec_id)
);
create index if not exists records_shop_seq on public.records(shop_id, seq);

-- ---------- SÉCURITÉ : aucune table accessible directement ----------
alter table public.admins          enable row level security;
alter table public.shops           enable row level security;
alter table public.devices         enable row level security;
alter table public.activation_keys enable row level security;
alter table public.records         enable row level security;
revoke all on all tables    in schema public from anon, authenticated;
revoke all on all sequences in schema public from anon, authenticated;
-- (l'application et la page admin passent uniquement par les fonctions ci-dessous)

-- ---------- OUTILS INTERNES ----------
create or replace function public._rand_chars(n int, alphabet text) returns text
language plpgsql set search_path = public, extensions as $$
declare r text := ''; b bytea := gen_random_bytes(n); i int;
begin
  for i in 0..n-1 loop
    r := r || substr(alphabet, (get_byte(b, i) % length(alphabet)) + 1, 1);
  end loop;
  return r;
end $$;

create or replace function public._ms(t timestamptz) returns bigint
language sql immutable as $$ select (extract(epoch from t) * 1000)::bigint $$;

create or replace function public._is_admin() returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.admins where lower(email) = lower(coalesce(auth.jwt() ->> 'email', '')))
$$;

-- Statut d'un téléphone : fin d'essai (7 jours dès la 1re ouverture, même après réinstallation) + licence
create or replace function public._status(p_device text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare d public.devices%rowtype; s public.shops%rowtype; v_trial timestamptz; v_lic timestamptz;
begin
  select * into d from public.devices where device_id = p_device;
  if d.shop_id is not null then select * into s from public.shops where shop_id = d.shop_id; end if;
  v_trial := least(d.first_seen, coalesce(s.created_at, d.first_seen)) + interval '7 days';
  v_lic   := greatest(d.license_until, s.license_until);
  return jsonb_build_object(
    'server_now', public._ms(now()),
    'trial_end', public._ms(v_trial),
    'license_until', public._ms(v_lic),
    'active', now() < greatest(v_trial, coalesce(v_lic, v_trial)));
end $$;

-- Vérifie identifiant + code à 4 chiffres (5 erreurs = blocage 15 min). Retourne null si OK.
create or replace function public._check_pin(p_shop text, p_pin text) returns text
language plpgsql security definer set search_path = public, extensions as $$
declare s public.shops%rowtype;
begin
  select * into s from public.shops where shop_id = upper(trim(p_shop));
  if not found then return 'bad_shop'; end if;
  if s.locked_until is not null and s.locked_until > now() then return 'locked'; end if;
  if s.pin_hash = crypt(coalesce(p_pin, ''), s.pin_hash) then
    if s.failed_attempts > 0 then update public.shops set failed_attempts = 0 where shop_id = s.shop_id; end if;
    return null;
  end if;
  if s.failed_attempts + 1 >= 5 then
    update public.shops set failed_attempts = 0, locked_until = now() + interval '15 minutes' where shop_id = s.shop_id;
  else
    update public.shops set failed_attempts = failed_attempts + 1 where shop_id = s.shop_id;
  end if;
  return 'bad_pin';
end $$;

-- ---------- FONCTIONS APPLICATION (appelées par l'APK) ----------
create or replace function public.sb_register_device(p_device text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
begin
  if p_device is null or length(p_device) < 8 or length(p_device) > 80 then
    return jsonb_build_object('ok', false, 'error', 'bad_device');
  end if;
  insert into public.devices(device_id) values (p_device)
    on conflict (device_id) do update set last_seen = now();
  return public._status(p_device) || jsonb_build_object('ok', true);
end $$;

create or replace function public.sb_create_shop(p_device text, p_name text, p_label text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare d public.devices%rowtype; v_id text; v_pin text; b bytea := gen_random_bytes(2);
begin
  perform public.sb_register_device(p_device);
  select * into d from public.devices where device_id = p_device;
  if not found then return jsonb_build_object('ok', false, 'error', 'bad_device'); end if;
  if d.shop_id is not null then return jsonb_build_object('ok', false, 'error', 'already_linked'); end if;
  loop
    v_id := public._rand_chars(6, 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789');
    exit when not exists (select 1 from public.shops where shop_id = v_id);
  end loop;
  v_pin := lpad(((get_byte(b, 0) * 256 + get_byte(b, 1)) % 10000)::text, 4, '0');
  insert into public.shops(shop_id, name, pin_hash, license_until)
    values (v_id, left(coalesce(p_name, ''), 80), crypt(v_pin, gen_salt('bf')), d.license_until);
  update public.devices set shop_id = v_id, label = left(p_label, 80), linked_at = now() where device_id = p_device;
  return jsonb_build_object('ok', true, 'shop_id', v_id, 'pin', v_pin, 'status', public._status(p_device));
end $$;

-- Lier un téléphone (restauration / 2e et 3e téléphone). Maximum 3 téléphones par boutique.
create or replace function public.sb_join_shop(p_device text, p_shop text, p_pin text, p_label text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare v_err text; v_shop text := upper(trim(p_shop)); v_cnt int; v_name text;
begin
  perform public.sb_register_device(p_device);
  v_err := public._check_pin(v_shop, p_pin);
  if v_err is not null then return jsonb_build_object('ok', false, 'error', v_err); end if;
  select count(*) into v_cnt from public.devices where shop_id = v_shop and device_id <> p_device;
  if v_cnt >= 3 then return jsonb_build_object('ok', false, 'error', 'devices_full'); end if;
  select name into v_name from public.shops where shop_id = v_shop;
  update public.devices set shop_id = v_shop, label = left(p_label, 80), linked_at = now() where device_id = p_device;
  return jsonb_build_object('ok', true, 'name', v_name, 'status', public._status(p_device));
end $$;

-- Synchronisation : envoie les changements du téléphone, renvoie ceux des autres téléphones
create or replace function public.sb_sync(p_device text, p_shop text, p_pin text, p_since bigint, p_records jsonb, p_label text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare v_err text; v_shop text := upper(trim(p_shop)); r jsonb; v_last bigint; v_batch jsonb; v_more boolean;
begin
  v_err := public._check_pin(v_shop, p_pin);
  if v_err is not null then return jsonb_build_object('ok', false, 'error', v_err); end if;
  if not exists (select 1 from public.devices where device_id = p_device and shop_id = v_shop) then
    return jsonb_build_object('ok', false, 'error', 'not_linked');
  end if;
  perform pg_advisory_xact_lock(hashtext(v_shop));
  for r in select value from jsonb_array_elements(coalesce(p_records, '[]'::jsonb)) loop
    insert into public.records(shop_id, kind, rec_id, upd, del, data)
    values (v_shop, r ->> 'kind', (r ->> 'id')::bigint, (r ->> 'upd')::bigint, coalesce((r ->> 'del')::boolean, false), r -> 'data')
    on conflict (shop_id, kind, rec_id) do update
      set upd = excluded.upd, del = excluded.del, data = excluded.data, seq = nextval('public.records_seq')
      where records.upd < excluded.upd;
  end loop;
  select coalesce(jsonb_agg(jsonb_build_object('kind', x.kind, 'id', x.rec_id, 'upd', x.upd, 'del', x.del, 'data', x.data) order by x.seq), '[]'::jsonb),
         coalesce(max(x.seq), p_since)
    into v_batch, v_last
    from (select * from public.records where shop_id = v_shop and seq > p_since order by seq limit 2000) x;
  v_more := exists (select 1 from public.records where shop_id = v_shop and seq > v_last);
  update public.shops   set last_sync = now() where shop_id = v_shop;
  update public.devices set last_seen = now(), label = coalesce(left(p_label, 80), label) where device_id = p_device;
  return jsonb_build_object('ok', true, 'records', v_batch, 'last_seq', v_last, 'more', v_more, 'status', public._status(p_device));
end $$;

create or replace function public.sb_shop_devices(p_device text, p_shop text, p_pin text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare v_err text; v_shop text := upper(trim(p_shop));
begin
  v_err := public._check_pin(v_shop, p_pin);
  if v_err is not null then return jsonb_build_object('ok', false, 'error', v_err); end if;
  return jsonb_build_object('ok', true, 'devices', coalesce((
    select jsonb_agg(jsonb_build_object('device_id', device_id, 'label', label, 'last_seen', public._ms(last_seen), 'me', device_id = p_device) order by linked_at)
    from public.devices where shop_id = v_shop), '[]'::jsonb));
end $$;

create or replace function public.sb_remove_device(p_shop text, p_pin text, p_target text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare v_err text; v_shop text := upper(trim(p_shop));
begin
  v_err := public._check_pin(v_shop, p_pin);
  if v_err is not null then return jsonb_build_object('ok', false, 'error', v_err); end if;
  update public.devices set shop_id = null where device_id = p_target and shop_id = v_shop;
  return jsonb_build_object('ok', true);
end $$;

-- Activation d'un code (30 jours). 5 mauvais essais = blocage 30 min.
create or replace function public.sb_activate_key(p_device text, p_key text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare d public.devices%rowtype; k public.activation_keys%rowtype;
begin
  perform public.sb_register_device(p_device);
  select * into d from public.devices where device_id = p_device;
  if not found then return jsonb_build_object('ok', false, 'error', 'bad_device'); end if;
  if d.key_locked_until is not null and d.key_locked_until > now() then
    return jsonb_build_object('ok', false, 'error', 'locked');
  end if;
  update public.activation_keys
     set used_at = now(), used_by_device = p_device, used_by_shop = d.shop_id
   where key = trim(p_key) and used_at is null
   returning * into k;
  if not found then
    if exists (select 1 from public.activation_keys where key = trim(p_key)) then
      return jsonb_build_object('ok', false, 'error', 'used');
    end if;
    if d.key_fails + 1 >= 5 then
      update public.devices set key_fails = 0, key_locked_until = now() + interval '30 minutes' where device_id = p_device;
    else
      update public.devices set key_fails = key_fails + 1 where device_id = p_device;
    end if;
    return jsonb_build_object('ok', false, 'error', 'invalid');
  end if;
  if d.shop_id is not null then
    update public.shops set license_until = greatest(coalesce(license_until, now()), now()) + make_interval(days => k.days) where shop_id = d.shop_id;
  else
    update public.devices set license_until = greatest(coalesce(license_until, now()), now()) + make_interval(days => k.days) where device_id = p_device;
  end if;
  update public.devices set key_fails = 0 where device_id = p_device;
  return jsonb_build_object('ok', true, 'status', public._status(p_device));
end $$;

-- ---------- FONCTIONS ADMIN (réservées à l'e-mail présent dans la table admins) ----------
create or replace function public.admin_is_admin() returns boolean
language sql stable security definer set search_path = public as $$ select public._is_admin() $$;

create or replace function public.admin_generate_keys(p_count int, p_days int default 30, p_note text default null)
returns setof public.activation_keys
language plpgsql security definer set search_path = public, extensions as $$
declare i int := 0; k text; keys text[] := '{}';
begin
  if not public._is_admin() then raise exception 'not_admin'; end if;
  p_count := least(greatest(p_count, 1), 500);
  p_days  := least(greatest(coalesce(p_days, 30), 1), 3650);
  while i < p_count loop
    k := public._rand_chars(5, 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789');
    -- mélange obligatoire : au moins 1 majuscule, 1 minuscule, 1 chiffre
    if k ~ '[A-Z]' and k ~ '[a-z]' and k ~ '[0-9]' and not exists (select 1 from public.activation_keys where key = k) then
      insert into public.activation_keys(key, days, note) values (k, p_days, p_note);
      keys := keys || k; i := i + 1;
    end if;
  end loop;
  return query select * from public.activation_keys where key = any(keys) order by key;
end $$;

create or replace function public.admin_list_keys() returns setof public.activation_keys
language sql stable security definer set search_path = public as $$
  select * from public.activation_keys where public._is_admin() order by created_at desc, key limit 3000
$$;

create or replace function public.admin_delete_key(p_key text) returns boolean
language plpgsql security definer set search_path = public as $$
begin
  if not public._is_admin() then raise exception 'not_admin'; end if;
  delete from public.activation_keys where key = p_key and used_at is null;
  return found;
end $$;

create or replace function public.admin_list_shops()
returns table (shop_id text, name text, devices int, created_at timestamptz, license_until timestamptz, last_sync timestamptz)
language sql stable security definer set search_path = public as $$
  select s.shop_id, s.name, (select count(*)::int from public.devices d where d.shop_id = s.shop_id),
         s.created_at, s.license_until, s.last_sync
  from public.shops s where public._is_admin() order by s.created_at desc limit 3000
$$;

create or replace function public.admin_summary() returns jsonb
language sql stable security definer set search_path = public as $$
  select case when public._is_admin() then jsonb_build_object(
    'shops',         (select count(*) from public.shops),
    'shops_active',  (select count(*) from public.shops where license_until > now()),
    'devices',       (select count(*) from public.devices),
    'keys_unused',   (select count(*) from public.activation_keys where used_at is null),
    'keys_used',     (select count(*) from public.activation_keys where used_at is not null))
  else null end
$$;

-- ---------- DROITS D'EXÉCUTION ----------
do $$
declare f record;
begin
  for f in
    select p.oid::regprocedure as sig, p.proname
    from pg_proc p join pg_namespace n on n.oid = p.pronamespace
    where n.nspname = 'public'
  loop
    execute format('revoke all on function %s from public, anon, authenticated', f.sig);
    if left(f.proname, 3) = 'sb_' then
      execute format('grant execute on function %s to anon, authenticated', f.sig);
    elsif left(f.proname, 6) = 'admin_' then
      execute format('grant execute on function %s to authenticated', f.sig);
    end if;
  end loop;
end $$;

-- Fin. Ensuite : Authentication > Users > Add user (tyros.petros@gmail.com + mot de passe, "Auto confirm").
