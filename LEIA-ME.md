# Rickflix — app IPTV para Android (celular e TV Box)

## Como gerar o APK (sem instalar nada no PC)
1. Crie um repositório no GitHub e envie todos os arquivos desta pasta (pode arrastar no site: "Add file → Upload files").
2. Abra a aba **Actions**. A tarefa "Gerar APK Rickflix" roda sozinha (ou clique em "Run workflow").
3. Ao terminar (~5 min), abra a execução e baixe **Rickflix-apk** — dentro está o `.apk`.

Alternativa: abra a pasta no **Android Studio** e use *Build → Build APK(s)*.

## Usuários
- O app abre direto na tela inicial: Continuar assistindo, Favoritos, Filmes, Séries e Canais.
- Abas: Início, Filmes, Séries, Canais (por categoria), Favoritos, Histórico.
- Pesquisa por título ou categoria (ignora acentos).
- Player com suporte a MP4, HLS (.m3u8) e DASH; retoma de onde parou.
- Funciona com controle remoto de TV Box.

## Painel administrativo
- Entrada escondida: **toque 5 vezes rápido no logo RICKFLIX** (ou tecla MENU do controle).
- Senha inicial: **admin123** — troque em "Trocar senha" no primeiro acesso.
- Adicionar/editar/excluir títulos, importar lista M3U (link ou arquivo), exportar o catálogo.
- Séries: no campo Episódios, uma linha por episódio: `temporada|episódio|título|link`

## Um catálogo para todos os aparelhos
1. Monte o catálogo no painel e use **Exportar catálogo** (gera `catalog.json`).
2. Hospede o arquivo num link direto (ex.: GitHub — botão "Raw").
3. Coloque esse link em `Config.DEFAULT_CATALOG_URL` (arquivo `Repo.kt`) antes de gerar o APK.
   Todo aparelho baixa o catálogo ao abrir o app — você atualiza o arquivo e todos recebem.
   Obs.: com link configurado, o catálogo online substitui edições locais ao abrir o app.

## Formato do catalog.json
```json
{ "items": [
  { "title": "Nome", "type": "filme | serie | canal", "category": "Ação",
    "year": "2024", "poster": "https://…jpg", "url": "https://…m3u8",
    "description": "Sinopse",
    "episodes": [ { "season": 1, "number": 1, "title": "Piloto", "url": "https://…" } ] }
] }
```

## Conteúdo
O app é só o player/catálogo: ele vem com vídeos de teste de domínio público.
Use apenas links que você tem direito de distribuir (conteúdo próprio, domínio público,
canais abertos que liberam o sinal, ou serviços licenciados).
