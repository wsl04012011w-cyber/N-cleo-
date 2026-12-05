# Guia de Ferramentas do Agente Termux (`termux-mcp-agent.mjs`)

Este documento descreve as **6 ferramentas remotas** expostas pela ponte Node.js + Cloudflare Tunnel (`termux-mcp-agent.mjs`) para que os modelos locais do **Núcleo Chat** atuem como um mini-agente capaz de inspecionar e operar o ambiente Termux e o armazenamento compartilhado do aparelho.

---

## 1. Como configurar no aparelho

1. No Termux:
   ```bash
   pkg update && pkg install -y nodejs cloudflared
   termux-setup-storage
   node termux-mcp-agent.mjs
   ```
2. Em outra aba do Termux, inicie o túnel seguro:
   ```bash
   cloudflared tunnel --url http://127.0.0.1:8765
   ```
3. No **Núcleo Chat**, abra o menu lateral → **Ajustes** → **Controle remoto (Termux)**:
   - Cole a URL HTTPS gerada pelo Cloudflare (ex.: `https://exemplo-aleatorio.trycloudflare.com`).
   - Cole o **Token** exibido pelo `termux-mcp-agent.mjs`.
   - Toque em **Salvar** e use **Testar conexão** (`/health`) para confirmar que as raízes permitidas e ferramentas estão acessíveis.

> **Ativação automática:** sempre que a URL e o Token estiverem preenchidos e salvos, o Núcleo Chat injeta automaticamente as instruções de agente no prompt de sistema interno e habilita o ciclo autônomo de ferramentas durante as respostas. Se os campos estiverem vazios, o chat funciona normalmente em modo local padrão.

---

## 2. Formato de chamada utilizado pelo modelo

Quando o modo agente está ativo, o modelo solicita ações emitindo um bloco `<tool_call>` por vez:

```xml
<tool_call>
{"name": "read_file", "arguments": {"filePath": "~/projeto/main.py"}}
</tool_call>
```

O app intercepta a chamada, executa `POST /call` com `Authorization: Bearer <TOKEN>` na URL do túnel e devolve o resultado em `<tool_response>` para o modelo continuar o raciocínio até produzir a resposta final ao usuário.

---

## 3. Catálogo de ferramentas

### `list_files`
Lista arquivos, pastas e links simbólicos dentro de um diretório permitido (até 200 entradas por chamada).

- **Parâmetros:**
  - `dirPath` *(string, opcional)*: Caminho da pasta (padrão: `~`). Suporta `~`, `~/...` ou caminhos absolutos dentro das raízes permitidas.
- **Retorno:** `{ ok, path, entries: [{ name, type, size }] }`
- **Exemplo:**
  ```xml
  <tool_call>
  {"name": "list_files", "arguments": {"dirPath": "~/storage/shared/Download"}}
  </tool_call>
  ```

### `read_file`
Lê o conteúdo textual (UTF-8) de um arquivo no Termux ou armazenamento compartilhado.

- **Parâmetros:**
  - `filePath` *(string, obrigatório)*: Caminho do arquivo.
  - `maxChars` *(number, opcional)*: Limite de caracteres lidos (padrão `32000`, intervalo `256..64000`).
- **Retorno:** `{ ok, path, size, truncated, content }`
- **Exemplo:**
  ```xml
  <tool_call>
  {"name": "read_file", "arguments": {"filePath": "~/app.py", "maxChars": 16000}}
  </tool_call>
  ```

### `write_file`
Cria um arquivo novo, sobrescreve um arquivo existente ou anexa conteúdo ao final.

- **Parâmetros:**
  - `filePath` *(string, obrigatório)*: Caminho do arquivo (a pasta pai precisa existir).
  - `content` *(string, obrigatório)*: Texto completo a gravar ou anexar.
  - `append` *(boolean, opcional)*: Se `true`, anexa ao final em vez de sobrescrever (`false` por padrão).
- **Retorno:** `{ ok, path, bytesWritten }`
- **Boas práticas:** antes de sobrescrever um arquivo existente, leia-o com `read_file` para não perder conteúdo importante.
- **Exemplo:**
  ```xml
  <tool_call>
  {"name": "write_file", "arguments": {"filePath": "~/hello.py", "content": "print('Olá, Termux!')\n"}}
  </tool_call>
  ```

### `delete_path`
Remove um arquivo ou pasta vazia específica dentro dos diretórios permitidos.

- **Parâmetros:**
  - `targetPath` *(string, obrigatório)*: Caminho exato do arquivo ou diretório vazio.
- **Retorno:** `{ ok, deleted }`
- **Restrições:** não permite apagar diretórios raiz nem caminhos fora das raízes autorizadas.
- **Exemplo:**
  ```xml
  <tool_call>
  {"name": "delete_path", "arguments": {"targetPath": "~/temp.log"}}
  </tool_call>
  ```

### `run_shell`
Executa um comando no terminal do Termux (`$SHELL -lc <command>`) e retorna código de saída, `stdout` e `stderr`.

- **Parâmetros:**
  - `command` *(string, obrigatório)*: Comando shell a executar.
  - `cwd` *(string, opcional)*: Diretório de trabalho (padrão: `~`).
- **Limites da ponte:** timeout entre `1000 ms` e `20000 ms` (padrão `15000 ms`) e saída limitada a `24000` caracteres.
- **Retorno:** `{ ok, exitCode, cwd, stdout, stderr, error? }`
- **Exemplo:**
  ```xml
  <tool_call>
  {"name": "run_shell", "arguments": {"command": "python3 --version && ls -la", "cwd": "~"}}
  </tool_call>
  ```

### `device_info`
Retorna metadados do ambiente Termux e sistema (`platform`, `arch`, `nodeVersion`, `hostname`, `homedir`, `allowedRoots`, `uptimeSec`, `freeMemMB`).

- **Parâmetros:** `{}` (nenhum obrigatório)
- **Exemplo:**
  ```xml
  <tool_call>
  {"name": "device_info", "arguments": {}}
  </tool_call>
  ```

---

## 4. Limites de segurança e diretórios permitidos

- **Autenticação:** todas as requisições HTTP exigem o cabeçalho `Authorization: Bearer <TOKEN>`.
- **Raízes permitidas (`ALLOWED_ROOTS`):** `~`, `~/storage`, `~/storage/shared`, `/sdcard` e `/storage/emulated/0` (resolvidos com `fs.realpathSync` para impedir escape por symlink).
- **Comandos bloqueados:** padrões destrutivos como `rm -rf /`, fork bombs, `mkfs` e `dd ... of=/dev/` são recusados pela ponte.
