-- BasketZ live sync: "price circles".
-- A circle is identified by the SHA-256 of a secret join code (the app never sends the code itself).
-- The tables are locked down: row level security is on with no policies, and all access goes through the
-- four functions below, which check that the circle exists and validate every value.

create table public.circles (
  key text primary key check (key ~ '^[0-9a-f]{64}$'),
  name text not null default '' check (char_length(name) <= 30),
  created_at timestamptz not null default now()
);

create sequence public.price_seq;

create table public.prices (
  circle_key text not null references public.circles (key) on delete cascade,
  store_key text not null,
  product_key text not null,
  size_key text not null default '',
  store_name text not null,
  product_name text not null,
  size text not null default '',
  price numeric(12, 2) not null check (price >= 0),
  t bigint not null default 0,
  author text not null default '',
  seq bigint not null default nextval('public.price_seq'),
  primary key (circle_key, store_key, product_key, size_key)
);

create index prices_circle_seq_idx on public.prices (circle_key, seq);

alter table public.circles enable row level security;
alter table public.prices enable row level security;

revoke all on table public.circles, public.prices from anon, authenticated;
revoke all on sequence public.price_seq from anon, authenticated;

-- Start a circle. Returns false if the key already exists.
create or replace function public.create_circle(p_key text, p_name text default '')
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
  n integer;
begin
  if p_key is null or p_key !~ '^[0-9a-f]{64}$' then
    raise exception 'bad key';
  end if;
  select count(*) into n from public.circles;
  if n >= 2000 then
    raise exception 'service full';
  end if;
  insert into public.circles (key, name) values (p_key, left(coalesce(p_name, ''), 30))
  on conflict (key) do nothing;
  return found;
end;
$$;

-- Does this circle exist, and what is it called?
create or replace function public.circle_info(p_key text)
returns jsonb
language sql
security definer
stable
set search_path = ''
as $$
  select coalesce(
    (select jsonb_build_object('exists', true, 'name', c.name) from public.circles c where c.key = p_key),
    jsonb_build_object('exists', false, 'name', '')
  );
$$;

-- Save prices. The newest price (by the phone's timestamp) wins. Returns how many rows changed.
-- Row format: {"s": store, "p": product, "z": size text, "k": size key, "v": price, "t": ms since 1970}
create or replace function public.sync_push(p_key text, p_author text, p_rows jsonb)
returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
  r jsonb;
  now_ms bigint := (extract(epoch from clock_timestamp()) * 1000)::bigint;
  n integer := 0;
  rc integer;
  total integer;
  v_store text;
  v_prod text;
  v_size text;
  v_skey text;
  v_sk text;
  v_pk text;
  v_price numeric;
  v_t bigint;
  v_author text := left(coalesce(p_author, ''), 30);
begin
  if p_key is null or not exists (select 1 from public.circles where key = p_key) then
    raise exception 'unknown circle';
  end if;
  if p_rows is null or jsonb_typeof(p_rows) <> 'array' or jsonb_array_length(p_rows) > 500 then
    raise exception 'bad rows';
  end if;

  -- One writer at a time per circle, so change numbers are assigned in commit order and pulls never miss a row.
  perform pg_advisory_xact_lock(hashtextextended(p_key, 0));

  select count(*) into total from public.prices where circle_key = p_key;
  if total > 3000 then
    raise exception 'circle full';
  end if;

  for r in select value from jsonb_array_elements(p_rows) loop
    begin
      v_store := btrim(r ->> 's');
      v_prod := btrim(r ->> 'p');
      v_size := btrim(coalesce(r ->> 'z', ''));
      v_skey := left(coalesce(r ->> 'k', ''), 40);
      v_price := round((r ->> 'v')::numeric, 2);
      v_t := least(greatest(coalesce((r ->> 't')::numeric, 0), 0), now_ms)::bigint;
    exception when others then
      continue;
    end;

    if v_store is null or v_prod is null or v_price is null then
      continue;
    end if;
    if char_length(v_store) not between 1 and 40
       or char_length(v_prod) not between 1 and 60
       or char_length(v_size) > 20
       or v_price < 0 or v_price > 1000000 then
      continue;
    end if;

    v_sk := regexp_replace(lower(v_store), '[^a-z0-9]', '', 'g');
    v_pk := regexp_replace(lower(v_prod), '[^a-z0-9]', '', 'g');
    if v_sk = '' or v_pk = '' then
      continue;
    end if;

    insert into public.prices as pr
      (circle_key, store_key, product_key, size_key, store_name, product_name, size, price, t, author)
    values
      (p_key, v_sk, v_pk, v_skey, v_store, v_prod, v_size, v_price, v_t, v_author)
    on conflict (circle_key, store_key, product_key, size_key) do update
      set store_name = excluded.store_name,
          product_name = excluded.product_name,
          size = excluded.size,
          price = excluded.price,
          t = excluded.t,
          author = excluded.author,
          seq = nextval('public.price_seq')
      where excluded.t > pr.t;
    get diagnostics rc = row_count;
    n := n + rc;
  end loop;
  return n;
end;
$$;

-- Get changes after change number p_since (0 for everything). Up to 500 rows per call; "more" says to call again.
create or replace function public.sync_pull(p_key text, p_since bigint default 0)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_rows jsonb;
  mx bigint;
begin
  if p_key is null or not exists (select 1 from public.circles where key = p_key) then
    raise exception 'unknown circle';
  end if;

  with page as (
    select * from public.prices
    where circle_key = p_key and seq > coalesce(p_since, 0)
    order by seq
    limit 500
  )
  select coalesce(
           jsonb_agg(jsonb_build_object('s', store_name, 'p', product_name, 'z', size, 'k', size_key,
                                        'v', price, 't', t, 'a', author, 'q', seq) order by seq),
           '[]'::jsonb),
         coalesce(max(seq), coalesce(p_since, 0))
    into v_rows, mx
  from page;

  return jsonb_build_object(
    'rows', v_rows,
    'seq', mx,
    'more', exists (select 1 from public.prices where circle_key = p_key and seq > mx)
  );
end;
$$;

revoke all on function public.create_circle(text, text) from public;
revoke all on function public.circle_info(text) from public;
revoke all on function public.sync_push(text, text, jsonb) from public;
revoke all on function public.sync_pull(text, bigint) from public;
grant execute on function public.create_circle(text, text) to anon, authenticated;
grant execute on function public.circle_info(text) to anon, authenticated;
grant execute on function public.sync_push(text, text, jsonb) to anon, authenticated;
grant execute on function public.sync_pull(text, bigint) to anon, authenticated;
