# Blueprint: Fidelidade 100% ao Windows 11 (Clippy)

**Projeto:** `Dextop-OneUI7-120Hz` (branch `antigravity-win11-120hz`)  
**Escopo:** Clone funcional de **Settings**, **File Explorer (`This PC`)**, **Task Manager nativo (`su`/Shizuku)** e **Atalhos Win11**.  
**Status:** Blueprint de arquitetura (nenhum arquivo de código existente foi alterado).

---

## 1. Diagnóstico do Estado Atual (Fatos Verificados)

| Arquivo inspecionado | Estado atual no Dextop | Aproveitamento / Gap para Win11 |
| --- | --- | --- |
| `plasma/BookSettings.kt` | `BookSettingsContent` com sidebar M3 (`340.dp`), `SearchPill`, `NavCard`, páginas `style`, `taskbar`, `statusbar`, `desktop`, `widgets`, `windows`, `experimental`, `about`. | Já possui `BookStore.displayScale`, `MirrorService.displayScaleChanged()`, `settings.wallpaper`, `settings.colorScheme`, `hotCorner`, `virtualDesktops`, `animationSpeed`. Falta layout Win11 Fluent/Mica (barra azul lateral no item ativo, breadcrumb `Parent > Child`, cards empilhados com chevron), além das categorias `Bluetooth & devices`, `Apps` e `Gaming / 120Hz`. |
| `plasma/BookDesktopFiles.kt` | Helper de script shell Base64 apenas para `~/Desktop` do container Linux (`listingScript`, `openScript`). | Não acessa armazenamento Android (`/storage/emulated/0`). O novo **File Explorer (`This PC`)** deve ler o filesystem Android diretamente via `java.io.File` / `StatFs` (com suporte opcional ao bridge Linux). |
| `plasma/BookWidgets.kt` | Define `BookHost`, `BookStore` (`dextop_book` `SharedPreferences`), `BookAppWidgets`, `BookLive` (mídia/bateria). | Expandir `BookStore` com novas chaves persistidas (`transparency_blur`, `accent_color_argb`, `game_focus_packages`, `win11_taskbar_align`) e adicionar métodos em `BookHost`: `openTaskManager()`, `openFileExplorer(path)`, `setDefaultLauncher()`. |
| `plasma/CompositedWindowShell.kt` (`L4600-4665`) | Já intercepta `meta+TAB`, `meta+D` (`togglePeek`), `meta+W/G`, `meta+SPACE`, `meta+DPAD_*`, `meta+1..9`, `ctrl+alt+DEL`. | Falta `Win` solo (abrir/fechar Start), `Alt+Tab` (além de `Meta+Tab`), `Ctrl+Shift+Esc` (Task Manager), `Win+E` (File Explorer), `Win+I` (Settings). |
| `PrivilegedAccess.kt` | Usa `DistributionPrivilegeRuntime` + fallback `Shizuku.getBinder()` (`IShizukuService.newProcess`). | Não possui sessão **`su` persistente** nem leitura contínua de `procfs`/`sysfs`. Precisa de `Win11PrivilegedShell` com `su` persistente primeiro e fallback Shizuku (`PrivilegedAccess`). |
| `HyperDroid-ref/src/assets/screen_1..5.webp` | `screen_1`: Start Menu centralizado + taskbar; `screen_2`: Settings `System`; `screen_3`: `System > Display`; `screen_4`: `Personalize > Colors`; `screen_5`: File Explorer `This PC`. | Referência visual canônica: superfícies escuras translúcidas (`#202020`/`#2C2C2C`), acento azul Win11 (`#4CC2FF`/`#0078D4`), bordas sutis `1.dp` (`#FFFFFF1A`), cantos `8.dp` em cards e `12.dp` em janelas. |

---

## 2. Design Visual Base (Win11 Fluent / Mica)

- **Cores (Dark padrão, Light opcional):**
  - Janela base (Mica): `#202020` (com blur se `transparency_blur == true`, ou sólido `#1C1C1C` quando desligado).
  - Sidebar: `#1E1E1E` / Card normal: `#2B2B2B` / Card hover: `#323232`.
  - Borda de controle: `1.dp` `#FFFFFF14`.
  - Indicador de item ativo na sidebar: pílula vertical `3.dp × 16.dp` à esquerda na cor de destaque (`accent_color_argb`, padrão `#4CC2FF`).
  - Toggle switch Win11: trilha `40.dp × 20.dp` em cápsula; OFF com borda clara transparente, ON preenchido com accent e bolinha escura.
- **Tipografia:** títulos `headlineSmall` SemiBold (`24.sp`), breadcrumb `Parent > Child`, corpo `14.sp`, legendas `12.sp` (`#B5B5B5`).
- **Janela embutida:** cabeçalho `36.dp` com ícone + título à esquerda e botões `—` (minimizar), `□` (maximizar), `×` (fechar com hover `#C42B1C`) à direita.

---

## 3. Settings (`BookSettings.kt` — Clone Win11)

Baseado diretamente em `screen_2.webp`, `screen_3.webp` e `screen_4.webp`:

- **Cabeçalho da sidebar:** avatar circular `This PC` + subtítulo `Local Account` + `SearchPill` estilo Win11 (`Find a setting`).
- **Mapeamento exato da sidebar:**

| ID da Página | Rótulo Win11 | Conteúdo / Subpáginas (`Parent > Child`) | Integração real no Dextop |
| --- | --- | --- | --- |
| `system` | **System** | Card de dispositivo (`This PC` + preview wallpaper + modelo `Build.MODEL`) → subcards: **`Display`** (Escala `100%/125%/150%/175%/200%` + Auto, **Refresh Rate / Hz** atual e alvo DP 120Hz, Orientação, Rotation Lock, Hide device navigation), **`Sound`**, **`Power & battery`**, **`Default Launcher`** (abre picker/role `HOME`). | `BookStore.displayScale`, `MirrorService.displayScaleChanged()`, `Display.supportedModes`, `Intent(Settings.ACTION_HOME_SETTINGS)` / `RoleManager.ROLE_HOME`. |
| `devices` | **Bluetooth & devices** | **`Mouse`** (velocidade, double-click, natural scroll), **`DualSense / Gamepads`** (status HID conectado `054c:0ce6`, bateria se disponível, link rápido para perfil), **`USB Hub & DisplayPort`** (dispositivos `UsbManager.deviceList`, aviso de isolamento PD/DP Alt-Mode/HID), **`Bluetooth`** (atalho para `ACTION_BLUETOOTH_SETTINGS`). | `InputManager`, `UsbManager`, `BluetoothAdapter` (somente leitura de status; **sem** varredura contínua em background). |
| `personalize` | **Personalize** | **`Colors`** (`Choose your mode`: System/Light/Dark, toggle **`Transparency Blur effects`**, `Accent color` com swatch `Current Color` + paleta 8×3), **`Background`** (Wallpaper Dextop/Bloom/Sistema/Custom), **`Taskbar`** (alinhamento central/esquerda, auto-hide, ícones fixados). | `settings.colorScheme`, `settings.wallpaper`, novas chaves `BookStore.TRANSPARENCY_BLUR` e `BookStore.ACCENT_COLOR`. |
| `apps` | **Apps** | **`Installed apps`** (lista pesquisável via `host.apps()`, botão abrir, fixar na taskbar, info do app, desinstalar), **`Startup apps`** (atalho para aba do Task Manager), **`Default apps`**. | `host.apps()`, `host.appInfo(pkg)`, `host.setPinned(pkg, ...)`. |
| `gaming` | **Gaming / 120Hz** | **`Game Focus Mode`** (lista configurável de `packageName` onde o modo foco 120Hz é ativado automaticamente; adicionar/remover apps da lista instalada), **`DP 120Hz Status (`dp120_ctl`)`** (leitura sob demanda do estado/saída de `dp120_ctl` — ex.: modo DP, Hz negociado, lane count — botão `Refresh` manual, sem loop em background), **`Virtual Desktops / Animations`**. | Nova chave `BookStore.GAME_FOCUS_PACKAGES` (`Set<String>`). Leitura via `Win11PrivilegedShell` apenas quando a página `gaming` está aberta/visível. |
| `about` | **About** | Especificações do dispositivo (`Build.MANUFACTURER`, `Build.MODEL`, SoC `Exynos 2200 / s5e9925`), versão Android/One UI, versão Dextop, kernel `uname -r`, status de privilégio (`su` / `Shizuku` / `None`). | `Build.*`, `PackageManager`, `Win11PrivilegedShell.mode`. |

- **Busca (`SearchPill`):** indexa todas as 6 categorias e subpáginas (`Display`, `Hz`, `Scale`, `Default Launcher`, `Mouse`, `DualSense`, `Hub USB`, `Blur`, `Accent`, `Game Focus`, `dp120_ctl`, `About`).

---

## 4. File Explorer (`This PC`)

Novo componente: `plasma/Win11FileExplorer.kt`, fiel a `screen_5.webp`:

- **Toolbar superior (`44.dp`):**
  - Botões de navegação: `←` (Back), `→` (Forward), `↑` (Up), `↻` (Refresh).
  - **Barra de breadcrumb:** `[ícone monitor] > This PC > Documents > ...` (cada segmento é clicável para pular direto; clique no espaço vazio alterna para edição de path textual).
  - **Caixa `Search` à direita:** filtra recursivamente/localmente por nome na pasta atual (com debounce `200ms`, zero I/O quando vazio).
- **Sidebar esquerda (`200.dp`):**
  1. `This PC` (raiz virtual)
  2. `Documents` (`/storage/emulated/0/Documents`)
  3. `Downloads` (`/storage/emulated/0/Downloads`)
  4. `Music` (`/storage/emulated/0/Music`)
  5. `Pictures` (`/storage/emulated/0/Pictures`)
  6. `Videos` (`/storage/emulated/0/Movies`)
  7. `Internal (C:)` (`/storage/emulated/0`)
  *(Se Linux container estiver ativo e `LINUX_DESKTOP_FOLDER` ligado, exibir entrada extra opcional `Linux (L:)` reutilizando `BookDesktopFiles`).*
- **Área principal:**
  - Quando em **`This PC`**:
    - Seção **`Folders (5)`**: grid 3 colunas com cards horizontais de ícone colorido Win11 (`Documents`, `Downloads`, `Music`, `Pictures`, `Videos`).
    - Seção **`Devices and drives`**: card `Internal (C:)` com barra de progresso azul (`used / total` via `StatFs`) e legenda ex.: `22.2 GB free of 48.6 GB`.
  - Dentro de uma pasta: lista ou grid com ícone por MIME, nome, data de modificação, tipo e tamanho.
  - **Ações:** duplo clique (ou clique único em touch) abre pasta ou arquivo via `FileProvider` + `Intent.ACTION_VIEW`; menu de contexto (clique direito) para `Open`, `Rename`, `Delete`, `New Folder`, `Copy path`.

---

## 5. Task Manager Win11 (`Ctrl+Shift+Esc`)

Novo componente: `plasma/Win11TaskManager.kt` + backend `plasma/Win11Telemetry.kt`.

### 5.1 Camada de Privilégio (`Win11PrivilegedShell`)
1. **Primário (`su` persistente):** mantém **um único** shell `su` aberto enquanto houver janela do Task Manager ativa (com marcador de fim de comando único, ex.: `__EOF_<id>__`, evitando `fork/exec` de `su` a cada tick).
2. **Fallback (`Shizuku`):** se `su` falhar/não estiver concedido, usa `PrivilegedAccess` (`IShizukuService.newProcess`).
3. **Sem privilégio:** exibe banner discreto `Limited mode (root/Shizuku unavailable)` e lê apenas o que é acessível sem root (`ActivityManager.MemoryInfo`, `BatteryManager`, `/proc/self`).

> **Regra Zero-Idle (`anti-cagada`):**
> - **O polling SÓ roda dentro de `LaunchedEffect(isOpen && isVisible)`** na UI do Task Manager (intervalo `1500ms` para `Processes`/`Details` e `1000ms` para `Performance`).
> - Quando a janela é **fechada, minimizada ou oculta**, o coroutine é cancelado **imediatamente** e o stream `su` persistente é fechado (`exit\n` + `destroy()`) — garantindo **`0%` CPU e `0` wakeups em idle**.
> - **Proibido** `dumpsys` em loop (`dumpsys SurfaceFlinger`, `dumpsys display`, `dumpsys wifi`). Apenas leituras leves de `procfs`/`sysfs`.

### 5.2 Abas (Sidebar esquerda Win11)

| Aba | Dados exibidos | Fonte real (`su` / Shizuku) | Ações |
| --- | --- | --- | --- |
| **Processes** | Agrupado por `Apps` e `Background processes`; colunas `Name`, `PID`, `CPU %`, `Memory (MB)`, `UID`. Ordenação clicável no cabeçalho. | `ps -eo pid,uid,pcpu,rss,comm` + cruzamento de `comm`/pacote com `PackageManager` para ícone/rótulo amigável. | Selecionar + **`End task`** (`am force-stop <pkg>` para apps Android; `kill -9 <pid>` para binários nativos). Confirmação para processos de sistema (`uid < 10000`). |
| **Performance** | Gráficos de linha Win11 (histórico de 60 amostras) para: **CPU**, **Memory**, **GPU (Xclipse 920)**, **Battery / Power**. Rodapé com KPIs em grade (`Utilization`, `Speed`, `Temp`, `Watts`, `Processes`). | Ver tabela de nodes na seção 5.3. | Pausar/retomar gráfico, copiar resumo. |
| **Startup apps** | Lista de apps com `RECEIVE_BOOT_COMPLETED` / serviços persistentes; status `Enabled` / `Disabled`. | Consulta `PackageManager.queryBroadcastReceivers` (BOOT_COMPLETED) + verificação sob demanda. | Abrir App Info (`host.appInfo(pkg)`), ou desativar/ativar via `pm disable-user` / `pm enable` (somente com confirmação). |
| **Details** | Tabela crua ordenada por PID/CPU/RSS: `Name`, `PID`, `UID`, `CPU %`, `RSS (KB)`. | Mesma saída de `ps -eo pid,uid,pcpu,rss,comm` (sem chamada extra). | **`End task`** (`kill -9 <pid>`). |

### 5.3 Coleta Unificada em Único Batch (Exynos 2200 / `s5e9925`)

Um único comando enviado por tick ao `su` persistente (zero overhead de spawn):

| Métrica | Node / Comando | Cálculo |
| --- | --- | --- |
| **CPU % total** | `/proc/stat` (primeira linha `cpu `) | `1 - (deltaIdle / deltaTotal)` entre tick anterior e atual. |
| **CPU freq (MHz)** | `/sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq` | Converte kHz → MHz (mostrar média ou clusters: Little `cpu0`, Mid `cpu4`, Prime `cpu7`). |
| **Memória** | `/proc/meminfo` (`MemTotal`, `MemAvailable`, `Cached`) | `used = MemTotal - MemAvailable`. |
| **GPU Exynos 2200 (`s5e9925`)** | Auto-descoberta em cache (1× ao abrir): `/sys/devices/platform/*.sgpu/gpu_busy` ou `utilisation`, `/sys/class/devfreq/*sgpu*/cur_freq` (ou `*gpu*` em `/sys/class/devfreq/`). | Exibe `%` de utilização e `MHz` atuais. Fallback `N/A` se o kernel não expor. |
| **CpuTemperature (°C)** | `/sys/class/thermal/thermal_zone*/type` + `temp` (cachear índices dos zones `BIG`/`MID`/`LITTLE`/`CPU`/`soc` uma única vez ao abrir). | Converte miligraus → `°C` (ex.: `temp / 1000f`). |
| **Watts da bateria** | `/sys/class/power_supply/battery/voltage_now` (`µV`) e `current_now` (`µA` ou `mA` conforme sinal/escala Samsung). | `W = (|V| * |I|) / 1e12` (se µV e µA); fallback via `BatteryManager` (`EXTRA_VOLTAGE` + `BATTERY_PROPERTY_CURRENT_NOW`). |
| **Processos** | `ps -eo pid,uid,pcpu,rss,comm --sort=-pcpu \| head -n 80` | Parsing estruturado; fallback `ps -eo pid,uid,pcpu,rss,comm` caso `--sort` não exista no Toybox. |

---

## 6. Atalhos de Teclado Win11 (`CompositedWindowShell.kt`)

Adicionar/ajustar no handler de teclado próximo à linha `4600` (respeitando `swallowedKeys` e ignorando quando um campo de texto do shell tem foco, exceto `Ctrl+Shift+Esc`):

| Atalho | Combinação Android (`KeyEvent`) | Ação Win11 | Estado atual |
| --- | --- | --- | --- |
| **`Win`** (tap solo, solto sem combo) | `KEYCODE_META_LEFT` / `META_RIGHT` | Abre/fecha **Start Menu** (`toggleStartMenu()`). | **Novo** (só acionar no `ACTION_UP` se nenhuma outra tecla foi pressionada durante o `META_DOWN`). |
| **`Alt+Tab`** | `alt && code == KEYCODE_TAB` | Abre/cicla **Task Switcher** (`showSwitcher(shift)`). | **Novo** (hoje existe apenas `meta && TAB`; manter ambos). |
| **`Win+D`** | `meta && code == KEYCODE_D` | Mostrar/restaurar Área de Trabalho (`togglePeek()`). | **Já existe** (`L4627`). |
| **`Ctrl+Shift+Esc`** | `ctrl && shift && code == KEYCODE_ESCAPE` | Abre **Task Manager** em primeiro plano (`openTaskManager()`). | **Novo**. |
| **`Win+E`** | `meta && code == KEYCODE_E` | Abre **File Explorer (`This PC`)** (`openFileExplorer()`). | **Novo**. |
| **`Win+I`** | `meta && code == KEYCODE_I` | Abre **Settings** (`openBookSettings("system")`). | **Novo**. |

---

## 7. Auditoria `anti-cagada` e Pontos de Validação

- **[FATO PROVADO EM CÓDIGO]:** `BookSettings.kt`, `BookDesktopFiles.kt`, `BookWidgets.kt`, `CompositedWindowShell.kt` e `PrivilegedAccess.kt` foram lidos e mapeados; os 5 screenshots de referência do HyperDroid foram inspecionados.
- **Trava Zero-Idle:** nenhum loop/daemon de background foi adicionado ao projeto; `Win11PrivilegedShell` e polling do Task Manager têm ciclo de vida 100% preso à visibilidade da janela (`LaunchedEffect` + `onDispose`).
- **Trava `dumpsys`:** zero uso de `dumpsys` em loop; telemetria usa apenas `/proc` e `/sys`.
- **Trava USB-C:** `Bluetooth & devices > USB Hub & DisplayPort` é estritamente somente leitura via `UsbManager` (não altera binding/endpoint/PD/DP Alt-Mode).
- **[PENDENTE DE MEDIÇÃO NO APARELHO]:**
  - Caminho exato do node `sgpu`/`devfreq` e da escala `current_now` (`µA` vs `mA`) no kernel **Exynos 2200 / AstralV5 (S23 FE One UI 7)**.
  - Formato exato da saída de `dp120_ctl` no aparelho real.
  - Suporte da flag `--sort=-pcpu` no `ps` do Toybox/One UI 7 (incluído fallback sem `--sort`).
