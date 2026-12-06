-- Respaldo maestro versionado de Tienda San Luis.
-- Una sola fila contiene el estado administrativo completo. La revisión evita
-- que una copia local antigua sobrescriba una versión más reciente de la nube.
create table if not exists public.store_snapshots (
  id integer primary key check (id = 1),
  revision bigint not null default 0,
  payload jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);

alter table public.store_snapshots enable row level security;
drop policy if exists "Bicenta reads store snapshot" on public.store_snapshots;
create policy "Bicenta reads store snapshot" on public.store_snapshots
for select to authenticated
using ((auth.jwt() ->> 'email') = 'leoniquinproducciones@gmail.com');

grant select on public.store_snapshots to authenticated;

create or replace function public.save_store_snapshot(
  p_expected_revision bigint,
  p_payload jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  current_revision bigint;
  next_revision bigint;
begin
  if (auth.jwt() ->> 'email') is distinct from 'leoniquinproducciones@gmail.com' then
    raise exception 'No autorizado';
  end if;

  if p_payload is null or jsonb_typeof(p_payload) <> 'object' then
    raise exception 'Respaldo inválido';
  end if;

  select revision into current_revision
  from public.store_snapshots
  where id = 1
  for update;

  if not found then
    if p_expected_revision <> 0 then
      return jsonb_build_object('ok', false, 'revision', 0);
    end if;
    insert into public.store_snapshots(id, revision, payload, updated_at)
    values (1, 1, p_payload, now())
    on conflict (id) do nothing
    returning revision into next_revision;

    if next_revision is null then
      select revision into current_revision from public.store_snapshots where id = 1;
      return jsonb_build_object('ok', false, 'revision', current_revision);
    end if;
    return jsonb_build_object('ok', true, 'revision', next_revision);
  end if;

  if current_revision <> p_expected_revision then
    return jsonb_build_object('ok', false, 'revision', current_revision);
  end if;

  next_revision := current_revision + 1;
  update public.store_snapshots
  set revision = next_revision, payload = p_payload, updated_at = now()
  where id = 1;

  return jsonb_build_object('ok', true, 'revision', next_revision);
end;
$$;

revoke all on function public.save_store_snapshot(bigint, jsonb) from public;
grant execute on function public.save_store_snapshot(bigint, jsonb) to authenticated;
