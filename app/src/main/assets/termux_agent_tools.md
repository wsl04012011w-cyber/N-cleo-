# Guia de Ferramentas do Agente Termux

O **Núcleo Chat** pode operar como um mini-agente conectado ao seu Termux via **Cloudflare Tunnel** (`termux-mcp-agent.mjs`).

## Configuração rápida

1. No Termux, execute:
   `node termux-mcp-agent.mjs`
2. Em outra aba do Termux, abra o túnel:
   `cloudflared tunnel --url http://127.0.0.1:8765`
3. Em **Ajustes → Controle remoto (Termux)**, informe a URL `https://...trycloudflare.com` e o **Token** exibido no Termux, depois toque em **Salvar**.

Quando ambos os campos estiverem salvos, o app ativa automaticamente o protocolo interno de ferramentas e exibe um checklist ao vivo com cada ação executada pelo modelo.

---

## Ferramentas disponíveis

### 1. `list_files`
Lista arquivos e pastas (até 200 itens) dentro de `~`, `~/storage`, `/sdcard` ou `/storage/emulated/0`.
- `dirPath` *(opcional)*: caminho da pasta (padrão `~`).

### 2. `read_file`
Lê o conteúdo UTF-8 de um arquivo.
- `filePath` *(obrigatório)*: caminho do arquivo.
- `maxChars` *(opcional)*: máximo de caracteres (`256..64000`, padrão `32000`).

### 3. `write_file`
Cria, sobrescreve ou anexa texto em um arquivo.
- `filePath` *(obrigatório)*: caminho do arquivo.
- `content` *(obrigatório)*: conteúdo a gravar.
- `append` *(opcional)*: `true` para anexar ao final; `false` para sobrescrever.

### 4. `delete_path`
Remove um arquivo ou pasta vazia específica dentro das raízes permitidas.
- `targetPath` *(obrigatório)*: caminho do item a excluir.

### 5. `run_shell`
Executa um comando shell no Termux (`timeout` máx. `20s`, saída máx. `24.000` caracteres).
- `command` *(obrigatório)*: comando a executar.
- `cwd` *(opcional)*: diretório de trabalho (padrão `~`).

### 6. `device_info`
Retorna sistema operacional, arquitetura, `homedir`, raízes permitidas, `uptimeSec` e `freeMemMB`.

---

## Segurança
- Autenticação via `Authorization: Bearer <TOKEN>`.
- Acesso restrito às raízes permitidas (`ALLOWED_ROOTS`) com proteção contra `rm -rf /`, `mkfs`, `dd` e fork bombs.
