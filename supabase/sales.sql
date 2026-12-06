-- Ventas administrativas con clave idempotente.
-- Ejecutar en Supabase > SQL Editor antes de instalar esta compilación.
create table if not exists public.sales (
  id bigint primary key,
  sale_date text not null,
  customer_name text not null default 'Cliente no especificado',
  phone_number text not null default '',
  total numeric(12,2) not null check (total >= 0),
  lines jsonb not null default '[]'::jsonb,
  voided_at text not null default '',
  void_reason text not null default '',
  source_order_id bigint unique,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
alter table public.sales enable row level security;
drop policy if exists "Bicenta manages sales" on public.sales;
create policy "Bicenta manages sales" on public.sales
for all to authenticated
using ((auth.jwt() ->> 'email') = 'leoniquinproducciones@gmail.com')
with check ((auth.jwt() ->> 'email') = 'leoniquinproducciones@gmail.com');
grant select, insert, update, delete on public.sales to authenticated;
create index if not exists sales_sale_date_idx on public.sales (sale_date);
