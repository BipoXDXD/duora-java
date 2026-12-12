-- V144: idioma da conta, para e-mails e avisos. Nasce do idioma do pedido que cria a conta. O default
-- cobre as contas que ja existem e as que a versao anterior criar durante o deploy.
alter table conta
    add column idioma text not null default 'pt' check (idioma in ('pt', 'en'));

comment on column conta.idioma is
    'Idioma dos e-mails e avisos: pt ou en. Nao e o idioma que a pessoa fala.';
