# code-improve Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bucle autonomo que reduce hotspots medidos por `code-metrics`, una clase por iteracion, con gate y un commit por clase en rama propia.

**Architecture:** Skill orquestadora (solo humano) + helper Java determinista `Improve.java` para estado/git/gate + subagente ejecutor `code-improver` con contexto limpio por iteracion. La medicion la hace `code-metrics`; `code-improve` solo consume `latest.json`/`baseline.json`.

**Tech Stack:** Java 25 single-file (multi-file source launcher), git CLI, skill `code-metrics` (PMD 7, JaCoCo), Claude Code custom agents.

**Spec:** `~/.claude/skills/code-improve/DESIGN.md`

## Global Constraints

- Nunca tocar `pom.xml`, `application*.yml|properties`, migraciones, contratos externos; nunca push.
- Tope por iteracion: 6 ficheros tocados, 2 clases nuevas, 3 movimientos.
- Gate: `tests.failures+errors==0`, objetivo en `delta.baseline.improved|removed`, ninguna clase del baseline en `worsened`, `summary.critical <= baseline`.
- Estado en `.metrics/improve-state.json`; informe `.metrics/IMPROVE-<yyyyMMdd-HHmm>.md`.
- Estilo de codigo: reglas de `~/.claude/CLAUDE.md` (variables fuera de bucles, sin comentarios obvios).

---

### Task 1: Helper `Improve.java`

**Files:**
- Create: `~/.claude/skills/code-improve/scripts/Improve.java`
- Create: `~/.claude/skills/code-improve/scripts/Json.java` (copia de `code-metrics/scripts/Json.java`)
- Test: `~/.claude/skills/code-improve/scripts/HelperTest.java` (copia git del fixture de code-metrics en un temporal)

**Interfaces (CLI, salida JSON en stdout, rc 0/1):**
- `init --repo R [--iterations N] [full|package P|diff [B]]` -> `{branch, baseSha, mode, iterations, created:boolean, baselineLine}`; rc 1 con `{error}` si arbol sucio o sin git.
- `status --repo R` -> estado completo.
- `next --repo R` -> `{iteration, fqn, file, module, action, reasons[], class:{...}, flaggedMethods:[...], remaining}` o `{done:true, reason}`.
- `gate --repo R --target FQN` -> `{passed, reasons[], tests, line, before, after}`.
- `commit --repo R --target FQN --iteration I --summary "texto"` -> `{commit, message}`; registra `done`.
- `revert --repo R --target FQN --iteration I --reason "texto"` -> `{reverted:true}`; registra `skipped`.
- `record-plan --repo R --target FQN --iteration I --summary "texto"` (dry-run) -> registra en `planned[]`.
- `report --repo R` -> escribe IMPROVE md, devuelve `{path, line}`.

- [x] Copiar `Json.java`.
- [x] Escribir `Improve.java` con `Git` minimo (status --porcelain, rev-parse, checkout -b, add, commit, checkout -- ., clean -fd), `Metrics` (localiza `~/.claude/skills/code-metrics`, ejecuta `java -cp lib/* scripts/CodeMetrics.java ...`), `State` (lee/escribe JSON), y los subcomandos.
- [x] Escribir `HelperTest.java`: copia fixture -> `git init`, commit inicial -> `init` crea rama y baseline -> `next` = `demo.core.OrderProcessor` -> `gate` sin cambios: `passed=false` con motivo "objetivo no mejorado" -> romper `OrderProcessorTest` -> `gate` falla por tests -> `revert` deja `git status` limpio -> reducir `complex()` a 3 ifs -> `gate` `passed=true` -> `commit` crea commit y `done` -> `report` genera md. Sale `HELPER OK` o rc 1.
- [x] Ejecutar `HelperTest.java` hasta verde.

### Task 2: Ejecutor

**Files:**
- Create: `~/.claude/agents/code-improver.md` (frontmatter: name, description, tools: Read, Edit, Write, Bash, Glob, Grep; model: opus)
- Create: `~/.claude/skills/code-improve/references/executor-prompt.md`

- [x] Prompt del agente: rol, reglas permitido/prohibido, orden de trabajo (CLAUDE.md del repo, clase y tests, `check-legacy` si cobertura<60 y loc>50, caracterizacion, plan <=3 movimientos en `.metrics/improve/<i>-<Clase>.md`, aplicar, `mvn -q -o test-compile`, tests de la clase, `code-quality`), tope de tamano, `dataClass` -> `java-record-refactor`, formato del resumen final (ficheros, movimientos, tests anadidos, riesgos), modo dry-run y modo reparacion.
- [x] Plantilla con marcadores `{{repo}}`, `{{iteration}}`, `{{fqn}}`, `{{file}}`, `{{action}}`, `{{reasons}}`, `{{classJson}}`, `{{mode}}` (`normal|dry-run|repair`), `{{gateOutput}}`.

### Task 3: Skill orquestadora

**Files:**
- Create: `~/.claude/skills/code-improve/SKILL.md` (`disable-model-invocation: true`)

- [x] Pasos: parsear argumentos -> `init` -> confirmar al humano (rama, modo, N) -> bucle con `next`/Agent/`gate`/`commit`|reparar|`revert` -> parada por `done` o dos skipped seguidos -> `report` -> respuesta final (rama, `git log --oneline`, tabla).
- [x] Tabla de errores frecuentes (arbol sucio, `code-metrics` sin bootstrap, gate falla por Docker, rutas Windows).

### Task 4: Verificacion end-to-end

- [x] `HelperTest` verde tras cualquier cambio.
- [x] `back-auth-service`: `/code-improve --repo ... --iterations 3 --dry-run`; revisar planes en `.metrics/improve/`.
- [x] `back-auth-service`: `--iterations 2` real; revisar `git log`, `IMPROVE-*.md`, estado.
- [x] Agente limpio siguiendo solo `SKILL.md` sobre el fixture git temporal; corregir friccion.
- [x] Actualizar memoria del proyecto.
