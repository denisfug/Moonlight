# Backend para Moonlight Account — comparação técnica

Documento para decisão. Nenhuma infraestrutura foi contratada ou configurada —
este é o levantamento pedido antes de qualquer provisionamento.

## O que o backend precisa resolver

Sincronizar entre Android, Desktop (Windows/Linux) e PS4:
perfil, biblioteca, favoritos, histórico, progresso de reprodução, playlists
próprias, dispositivos vinculados e revogação de sessão.

Hoje (sem backend) isso já funciona **parcialmente** de forma manual: tanto o
Desktop (`Library::exportJson()/mergeFrom()`) quanto o Android
(`LibraryRepository.exportJson()/mergeFrom()`) exportam/importam a biblioteca
como um JSON, com resolução de conflito "last-write-wins" por `updatedAt`.
Isso é transferência manual (ex.: via QR code, arquivo compartilhado), não
sincronização automática em tempo real.

## Comparação

| Critério | Firebase (Firestore + Auth) | Supabase (Postgres) | Servidor próprio (VPS) |
|---|---|---|---|
| **Custo inicial** | Gratuito (Spark) | Gratuito | ~US$ 5–6/mês (VPS 1GB) |
| **Limite grátis** | Auth ilimitado (email/Google/Apple/GitHub); Firestore 1 GiB armazenado, 10 GiB/mês egress, 20 mil escritas/dia, 50 mil leituras/dia | 500 MB banco por projeto, 1 GB arquivos, 5 GB egress/mês, 50 mil usuários ativos/mês, **pausa após 7 dias sem uso** (2 projetos no máximo) | Sem limite artificial — só o hardware contratado |
| **Quando passa a cobrar** | Acima das cotas diárias do Firestore (plano Blaze, paga só o excedente) | Upgrade para Pro US$ 25/mês (remove pausa, 8 GB banco, 100 mil usuários) | Fixo desde o início |
| **Segurança** | Regras de acesso por documento (Firestore Security Rules), Auth gerenciado pelo Google, tokens JWT | Row Level Security nativa do Postgres, Auth gerenciado, JWT | Você implementa tudo (TLS, hashing de senha, rate limit, RLS manual) |
| **Escalabilidade** | Alta, gerenciada pelo Google, sem administração | Alta, gerenciada, baseada em Postgres (mais previsível para queries relacionais) | Depende de você escalar verticalmente/horizontalmente |
| **Sincronização Android + Desktop + PS4** | SDKs oficiais Android/Web/Node — PS4 exigiria cliente REST manual via HTTP (não há SDK para PS4, mas a API REST do Firestore funciona com HttpClient já existente no projeto) | Mesma situação: SDKs para Android/web, PS4 via REST/PostgREST (Supabase expõe API REST automática sobre o Postgres, fácil de consumir com HttpClient puro) | Você define o protocolo (REST/WebSocket) — controle total, mas todo o trabalho de client é seu em cada plataforma |
| **Manutenção** | Nenhuma — serviço gerenciado | Nenhuma — serviço gerenciado, mas projeto free *pausa* sozinho por inatividade (precisa de um ping periódico se o uso for baixo) | Você mantém: atualizações de SO, backups, monitoramento, certificados |
| **Dependência de terceiros** | Alta (Google) | Média (Supabase é open source — dá para auto-hospedar o mesmo stack depois, se quiser migrar) | Nenhuma (mas depende do provedor de VPS) |
| **Modelo de dados** | NoSQL (documentos) — bom para dados pouco relacionais (favoritos, histórico) | SQL relacional (Postgres) — mais natural para "contas, dispositivos, playlists com itens" que já têm relações | SQL ou NoSQL, sua escolha |
| **Ponto fraco principal** | Vendor lock-in forte com Google; cota de egress pode doer com muitas imagens/capas sincronizadas | Pausa automática do projeto gratuito por inatividade (resolvível com ping, mas é um detalhe a lembrar) | Trabalho manual de operação e segurança; único real risco de downtime por sua conta |

## Recomendação

**Supabase**, pelos motivos abaixo:

1. O modelo de dados do Moonlight Account (conta → dispositivos → biblioteca →
   favoritos → histórico) é relacional por natureza — mapeia diretamente em
   tabelas Postgres com chaves estrangeiras, o que é mais natural e mais fácil
   de depurar do que documentos NoSQL soltos do Firestore.
2. A API REST automática (PostgREST) do Supabase é consumível por **qualquer
   plataforma com um cliente HTTP** — incluindo o PS4, que já tem
   `core/net.hpp` (HttpClient próprio) funcionando com TLS. Não é necessário
   nenhum SDK nativo para PS4; chamadas REST simples resolvem.
3. Row Level Security do Postgres dá controle fino e auditável sobre "cada
   usuário só vê seus próprios dados" — mais transparente que regras do
   Firestore para quem já conhece SQL.
4. Sendo open source, elimina o pior cenário de vendor lock-in: se o projeto
   crescer e os custos do Supabase gerenciado não compensarem mais, o mesmo
   stack (Postgres + PostgREST + GoTrue) pode ser auto-hospedado num VPS sem
   reescrever a camada de dados.
5. O limite real a observar no plano grátis é a **pausa por inatividade**
   (7 dias) — resolvível com um ping programado (ex.: GitHub Actions agendado
   batendo num endpoint leve a cada poucos dias) até o momento de um upgrade
   fazer sentido.

### Estimativa de custo

| Fase | Custo mensal estimado |
|---|---|
| Desenvolvimento/testes | US$ 0 (free tier) |
| Lançamento inicial (até ~50 mil usuários ativos, <500 MB de dados) | US$ 0 |
| Crescimento (acima dos limites do free) | US$ 25/mês (plano Pro) + excedentes conforme uso |

### O que falta para aprovar

Esta recomendação não inclui nenhuma ação de provisionamento. Para seguir,
preciso de aprovação explícita para:

1. Criar a conta/projeto Supabase (gratuito).
2. Desenhar o schema (tabelas: `accounts`, `devices`, `library_items`,
   `favorites`, `playlists`, `sessions`) com RLS.
3. Implementar o cliente de sincronização incremental nas três plataformas,
   substituindo o export/import manual por sync automático quando configurado.

Nenhuma dessas ações foi tomada até aqui — aguardando sua decisão.
