# Plano Visual — Windows 11 Fluent Dark (Estilo HyperDroid)

> Escopo exclusivo: **camada visual/Compose** do Dextop Book (`moe.n4tsu.dextop.plasma`).
> Nenhum arquivo de performance (`build-oneui7-120hz.yml`, `InputDispatcher.kt`, `PlasmaEffects.kt`, `PrivilegedAccess.kt`, `PerformanceHud.kt`) ou `.kt` existente foi alterado nesta etapa.

---

## 1. Diagnóstico do Estado Atual vs. Referência HyperDroid (`screen_1..5.webp`)

### Referência visual observada (`HyperDroid-ref/src/assets/screen_*.webp`)
- **`screen_1.webp` (Desktop + Start Menu):** wallpaper Win11 Bloom claro/azul, ícone `This PC` no topo esquerdo, **Taskbar inferior única** escura translúcida (Widgets à esquerda · Start Win11 azul + pill `Search` c/ clima + File Explorer + Settings c/ indicador ativo azul no centro · tray à direita com chevron `^`, globe/network, volume, bateria, hora/data em 2 linhas e sino de notificação). **Start Menu flutuante centralizado** escuro translúcido (Mica/Acrylic) com barra `Type here to search` pill no topo, seção `Apps` + botão sort (`↑↓`) e grade **6×3**, seção `Recommended`, e rodapé separado com avatar `This PC` à esquerda e ícone Power à direita.
- **`screen_2.webp` / `screen_3.webp` / `screen_4.webp` (Settings):** janela com barra lateral fixa (`This PC` + `Local Account`, itens `System`, `Bluetooth & devices`, `Personalize`, `Apps`, `Accounts`, `Time & language`, `Privacy & security`, `PC Update` — item ativo com fundo elevado e barra vertical azul de 3dp à esquerda), breadcrumb `Personalize > Colors`, cards empilhados com cantos `8dp`, **toggle `Transparency Blur effects`** (`Windows and surfaces appear blurred translucent`) e grade de *Accent color*.
- **`screen_5.webp` (File Explorer):** barra de endereço pill + busca à direita, sidebar à esquerda, seções `Folders (5)` e `Devices and drives` com barra de progresso azul Win11.

### O que existe hoje no Dextop Book
| Aspecto | Hoje (`PlasmaTheme.kt` / `Book*.kt`) | Alvo Win11 Fluent Dark |
| :--- | :--- | :--- |
| **Paleta** | `PlasmaTheme.breezeDark` (`#202326`, `#141618`, `#2A2E32`, accent Breeze `#3DAEE9`) em `PlasmaTheme.kt:39-62`. `BookTheme.scheme()` (`Book.kt:70-73`) usa `dynamicDarkColorScheme` (Material You) — não Fluent. | **Fluent Dark fixo**: Mica `#202020`, Surface/Card `#2B2B2B`, Base/Taskbar/Footer `#1C1C1C`, Borda hairline `#FFFFFF14` (`1dp`), Accent `#60CDFF` (dark primary/active) / `#0078D4` (brand/filled). |
| **Raios de borda** | Muito arredondados (Material 3 Expressive): painéis `28.dp` (`BookPanels.kt:66`), Start/Launcher `28.dp` (`BookUi.kt:875`), Dock items `14.dp` (`BookUi.kt:822`), cards/tiles `20..24.dp` (`BookPanels.kt:141,393,564`), `BookGroup` `20.dp`/`4.dp` (`BookKit.kt:275-276`), `BookIconButton` `CircleShape` (`BookKit.kt:176`), `LauncherButton` `MaterialShapes.Cookie9Sided` (`BookUi.kt:787`). | **Win11 Fluent**: janelas/Start/painéis `12.dp`, cards/list items `8.dp`, botões/campos/dock items `6.dp` (Search pill e switches `CircleShape`), borda `1.dp` `#FFFFFF14`. |
| **Barras** | **Duas barras**: `StatusBar()` no topo (`TOP_BAR = 36.dp`, `BookUi.kt:628,1777`) + `Dock()` embaixo (`DOCK = 60.dp`, `BookUi.kt:731,1778`) com apenas `LauncherButton` + apps centralizados. | **Taskbar única inferior (`48.dp`)**: Widgets à esquerda · Start (4 quadrados Win11) + Search pill + apps (indicador ativo `#60CDFF` `16×3dp`) no centro · tray à direita (`^`, rede, som, bateria, hora/data 2 linhas, sino). `StatusBar()` ocultada no modo Win11 (`topInset = 0`). |
| **Start Menu** | `Launcher()` (`BookUi.kt:848-918`): `Surface` opaco `colors.surfaceContainer`, barra de busca + botão expand/collapse, apenas grade `LazyVerticalGrid(GridCells.Adaptive(100.dp))` — sem seção `Recommended`, sem rodapé usuário/energia, sem borda `#FFFFFF14`, sem blur. | Start flutuante (`640×620.dp`, `12.dp`, borda `1.dp` `#FFFFFF14`, fundo `#CC202020` + Haze opcional): busca pill no topo, `Apps` (grade **6 colunas** + sort), `Recommended`, rodapé `#B31C1C1C` (avatar `This PC` + Power). |
| **Tipografia** | `Typeface.create("sans-serif", ...)` (`PlasmaTheme.kt:95-97`), sem `Typography` customizada passada para `MaterialExpressiveTheme` (`BookUi.kt:423`). | Manter `sans-serif` (ou `Roboto` / `Segoe UI Variable` se licenciada/empacotada), com `Typography` Fluent (`titleLarge` 20sp SemiBold, `titleMedium` 14sp SemiBold, `bodyMedium` 13sp, `labelLarge` 12sp). |
| **Blur / Transparência** | Zero blur em Compose; superfícies sólidas ou alpha fixo (`.94f` na Dock em `BookUi.kt:741`). | Toggle `Transparency Blur effects` via **`chrisbanes/haze`** (fallback alpha sólido quando desligado ou em GPU/FPS restrito). |

---

## 2. Tokens de Cor — Windows 11 Fluent Dark

```kotlin
internal object FluentDark {
    val MicaBase          = Color(0xFF202020) // janelas, Start, painéis
    val SurfaceCard       = Color(0xFF2B2B2B) // cards, hover leve, controles
    val SurfaceElevated   = Color(0xFF323232) // hover ativo, dropdowns
    val TaskbarBase       = Color(0xFF1C1C1C) // taskbar, rodapé Start, fundo base
    val BorderHairline    = Color(0x14FFFFFF) // #FFFFFF14 (8% branco, 1.dp)
    val BorderStrong      = Color(0x26FFFFFF) // foco / campos
    val AccentPrimary     = Color(0xFF60CDFF) // dark accent (indicador ativo, switch, links)
    val AccentBrand       = Color(0xFF0078D4) // ícone Win11 / botões primários
    val TextPrimary       = Color(0xFFFFFFFF)
    val TextSecondary     = Color(0xFFB3B3B3)
    val TextDisabled      = Color(0xFF717171)
    val HoverOverlay      = Color(0x14FFFFFF) // 8% branco
    val ActiveOverlay     = Color(0x1FFFFFFF) // 12% branco
    val TaskbarTranslucent = Color(0xCC1C1C1C) // 80% alpha quando blur ON
    val MicaTranslucent    = Color(0xD9202020) // 85% alpha quando blur ON
    val FooterTranslucent  = Color(0xB31C1C1C) // 70% alpha rodapé Start
}
```

Mapeamento direto em `BookTheme.scheme(context, dark)` (`Book.kt:70-73`) e `BookTheme.palette()` (`Book.kt:76-101`):
- `surface` / `background` → `TaskbarBase` (`#1C1C1C`)
- `surfaceContainer` → `MicaBase` (`#202020`)
- `surfaceContainerHigh` → `SurfaceCard` (`#2B2B2B`)
- `surfaceContainerHighest` → `SurfaceElevated` (`#323232`)
- `primary` → `AccentPrimary` (`#60CDFF`)
- `primaryContainer` → `AccentBrand` (`#0078D4`)
- `outlineVariant` → `BorderHairline` (`#FFFFFF14`)
- `onSurface` / `onSurfaceVariant` → `#FFFFFF` / `#B3B3B3`

---

## 3. Regra Anti-Lag Obrigatória (`Transparency Blur effects`)

> **PROIBIDO** aplicar `hazeEffect` ou qualquer `RenderEffect` sobre `SurfaceView`, `TextureView` ou áreas de vídeo/jogo ao vivo (Chromium, games, apps em `VirtualDisplay`).

- **Onde o blur é permitido (exclusivamente):**
  1. **Taskbar** (`Dock()` em `BookUi.kt:731`)
  2. **Start Menu** (`Launcher()` em `BookUi.kt:848`)
  3. **Painéis flutuantes** (`BookPanelSurface()` em `BookPanels.kt:63`: Quick Settings, Notificações, Calendário, Mídia, TaskbarMenu)
  4. **Menus de contexto** (chrome Compose sobre wallpaper/desktop)
- **Como isolar:** o `Modifier.hazeSource(state = hazeState)` deve ser anexado **APENAS ao layer do wallpaper estático / desktop grid** (`desktop` em `BookUi.kt:289`), **nunca** ao `windowsLayerView` nem a `SurfaceView`s de apps. Assim, o blur fica GPU-bound apenas sobre a textura estática do wallpaper (custo ~0 em 120Hz).
- **Fallback automático:** quando `BookStore.TRANSPARENCY_BLUR == false`, remover `hazeEffect` e renderizar fundo opaco/semi-opaco (`#F2202020` / `#F21C1C1C`) + borda `1.dp` `#FFFFFF14`.

---

## 4. Dependências Gradle Exatas

Em `android/app/build.gradle.kts` (bloco `dependencies`, linhas `187-212`):

```kotlin
// Blur em tempo real (Acrylic/Mica) para Compose — apenas em chrome/dock/Start/painéis
implementation("dev.chrisbanes.haze:haze:1.5.2")
// Ícones Fluent System (estilo Windows 11) em complemento/substituição aos Material Symbols
implementation("com.microsoft.design:fluent-system-icons:1.1.309")
```

> **Nota:** validar compatibilidade do `haze` com o Compose/Kotlin atual do projeto (`compileSdk 36`, `material3:1.5.0-alpha18`). Se preferir manter APK enxuto, usar `haze` puro (sem `haze-materials`) e definir `HazeStyle` customizado com `FluentDark.MicaTranslucent` e `blurRadius = 24.dp`.

---

## 5. Lista Exata de Arquivos e Linhas `.kt` a Editar (na etapa de implementação)

| Arquivo | Linhas | Alteração |
| :--- | :--- | :--- |
| `android/app/build.gradle.kts` | `187-212` | Adicionar `haze` e `fluent-system-icons`. |
| `.../plasma/PlasmaTheme.kt` | `39-62`, `95-97` | Adicionar `fluentDark` (ou atualizar tokens padrão) com `#202020`, `#2B2B2B`, `#1C1C1C`, `#FFFFFF14`, `#60CDFF`, `#0078D4`. |
| `.../plasma/Book.kt` | `70-101` | Trocar `dynamicDarkColorScheme()` em `BookTheme.scheme()` pelo `ColorScheme` Fluent Dark quando `dark == true` (manter `lightColorScheme()` para modo claro) e atualizar `BookTheme.palette()`. |
| `.../plasma/BookWidgets.kt` | `~94` (`BookStore`) | Adicionar chave `const val TRANSPARENCY_BLUR = "transparency_blur"` (default `true`). |
| `.../plasma/BookKit.kt` | `176`, `204`, `240`, `249`, `275-276` | Reduzir raios: `BookIconButton` (`6.dp`), `BookSlider` (`6.dp`/track `4.dp` estilo Win11), `BookListItem` (`8.dp` + borda `1.dp` `#FFFFFF14`), `BookGroup` (`8.dp` uniforme com `spacedBy(4.dp)`). |
| `.../plasma/BookPanels.kt` | `63-70`, `141`, `277`, `393-417`, `564`, `689` | `BookPanelSurface`: `RoundedCornerShape(12.dp)`, `BorderStroke(1.dp, FluentDark.BorderHairline)`, `hazeEffect` condicional + fallback `MicaBase`. Tiles e cards de notificação: `8.dp` e `BorderHairline`. |
| `.../plasma/BookUi.kt` | `229-236`, `289-302`, `423`, `628-729`, `731-842`, `848-918`, `943`, `1777-1778` | 1) Adicionar estado `transparencyBlur` + `HazeState` (`hazeSource` apenas no wallpaper/desktop `289`).<br>2) `TOP_BAR` → `0.dp` (ocultar `StatusBar` no modo Win11) e `DOCK = 48.dp` (`1777-1778`).<br>3) Reescrever `Dock()` (`731-782`): `Row` 3 slots — Widgets à esquerda · Start (ícone 4 quadrados `#0078D4`/`#60CDFF`, sem `Cookie9Sided`!) + Search pill + apps (`36.dp`, canto `6.dp`, indicador ativo `16×3.dp` `#60CDFF`) no centro · Tray à direita (`^`, rede, som, bateria, relógio 2 linhas, sino).<br>4) Reescrever `Launcher()` (`848-918`): `12.dp`, `BorderHairline`, `hazeEffect` condicional, busca pill, `Apps` (6 cols + sort), `Recommended`, rodapé `#1C1C1C` (avatar `This PC` + Power).<br>5) `AppCell` (`943`): raio `6.dp`.<br>6) Passar `Typography` Fluent em `MaterialExpressiveTheme` (`423`). |
| `.../plasma/BookSettings.kt` | `280-370` | Em *Personalize / Appearance*, adicionar `BookSwitchItem("Transparency Blur effects", ...)` ligado a `BookStore.TRANSPARENCY_BLUR` e seletor de Accent color (`#60CDFF`, `#0078D4`, etc.). |

> **Arquivos intocados:** `build-oneui7-120hz.yml`, `InputDispatcher.kt`, `PlasmaEffects.kt`, `PrivilegedAccess.kt`, `PerformanceHud.kt`.

---

## 6. Checklist Rápido de Validação Visual
- [ ] Taskbar única `48.dp` centralizada (Widgets · Start+Search+Apps · Tray 2 linhas).
- [ ] Start flutuante com busca + grade 6 cols + `Recommended` + rodapé `This PC`/Power.
- [ ] Borda `1.dp` `#FFFFFF14` visível em Start, painéis e cards sem poluição visual.
- [ ] Toggle `Transparency Blur effects` liga/desliga blur via `haze` instantaneamente.
- [ ] **Zero** `hazeEffect`/`RenderEffect` sobre `SurfaceView` ou vídeo/jogo ao vivo.
