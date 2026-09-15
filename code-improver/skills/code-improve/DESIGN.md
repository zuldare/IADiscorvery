# code-improve: agente mejorador iterativo (diseno, 2026-09-12)

Objetivo: reducir los hotspots que mide `code-metrics` en un proyecto Java/Maven, una clase por iteracion, con gate automatico y un commit por clase en una rama propia. El humano aprueba al inicio, revisa la rama al final.

## Componentes

| Pieza | Ruta | Responsabilidad |
|---|---|---|
| Skill orquestadora (solo humano) | `~/.claude/skills/code-improve/SKILL.md` | El bucle: init -> next -> ejecutor -> gate -> commit/reparar/revert -> record -> report. Decide que entra en la rama. |
| Helper de estado y git | `~/.claude/skills/code-improve/scripts/Improve.java` (+ copia de `Json.java`) | Subcomandos deterministas: `init`, `next`, `gate`, `commit`, `revert`, `report`, `status`. Unico que toca git y `improve-state.json`. |
| Plantilla del ejecutor | `~/.claude/skills/code-improve/references/executor-prompt.md` | Texto que el orquestador rellena con la salida de `next` y envia al subagente. |
| Subagente ejecutor | `~/.claude/agents/code-improver.md` (opus; Read, Edit, Write, Bash, Glob, Grep) | Lee, planifica, escribe tests, refactoriza, compila, lanza tests de la clase. Nunca commitea. |
| Dependencia | skill `code-metrics` | Medicion, baseline y delta. `code-improve` no calcula metricas. |

## Flujo

```
/code-improve --repo R [--iterations N=5] [full | package P | diff [B]] [--dry-run]

init    : arbol limpio (si no, parar) -> rama refactor/metrics-<yyyyMMdd> desde la actual
          (o continuar si ya estamos en refactor/metrics-*) -> code-metrics <modo> --set-baseline
          -> improve-state.json {branch, baseSha, mode, iterations, done[], skipped[]}
loop i  : next -> candidato (hotspots[] menos done/skipped; ninguno => fin)
          -> Agent(code-improver, prompt) -> resumen del ejecutor
          -> dry-run: record(plan) y siguiente
          -> gate --target fqn : code-metrics --quiet --coverage; evalua exito
          -> exito: commit --target fqn  |  fallo: Agent(reparar, salida del gate) -> gate
             -> exito: commit | fallo: revert + record skipped(motivo)
          -> dos skipped consecutivos => fin
report  : .metrics/IMPROVE-<yyyyMMdd-HHmm>.md + resumen al humano (rama, git log --oneline, tabla)
```

## Reglas del ejecutor

Idioma: todo el codigo escrito o modificado en `src/` (clases, tests, nombres, comentarios, Javadoc, `@DisplayName`) en ingles; planes, informes y mensajes de commit en espanol.

Permitido: codigo de produccion y tests del modulo de la clase objetivo; crear clases nuevas (max 2) y tests nuevos. Prohibido: `pom.xml`, `application*.yml`/properties, migraciones, firmas de endpoints y DTOs que salen por HTTP o colas, cualquier cambio de comportamiento observable, commits. Tope: 6 ficheros tocados; si el plan lo excede, solo el primer movimiento.

Orden de trabajo: leer `CLAUDE.md` del repo -> `--print class:<fqn>` ya viene en el prompt -> leer clase y tests existentes -> si cobertura < 60% y > 50 lineas, skill `check-legacy` -> si cobertura < 60%, tests de caracterizacion primero -> plan de <= 3 movimientos escrito en `.metrics/improve/<i>-<Clase>.md` -> aplicar -> `mvn -q -o test-compile` -> tests de la clase (`-Dtest=<Clase>*Test -Dsurefire.failIfNoSpecifiedTests=false`) -> `code-quality` como checklist -> resumen estructurado (ficheros tocados, movimientos, tests anadidos, dudas). Acciones por hallazgo segun `code-metrics/references/contract.md`; `dataClass` => skill `java-record-refactor`. Reglas globales de `~/.claude/CLAUDE.md` siempre.

## Gate (helper `gate`)

Ejecuta `code-metrics <modo> --quiet --coverage` y lee `latest.json`. Exito si y solo si:
1. `tests` existe y `failures + errors == 0`;
2. la clase objetivo esta en `delta.baseline.improved` o en `delta.baseline.removed` (partida en otras);
3. ninguna clase que existia en el baseline esta en `delta.baseline.worsened`;
4. `summary.critical` <= el del baseline.
Salida JSON: `{passed, reasons[], tests, line, target: {before, after}}` con `wmc`, `fanOut`, `cycloMax`, `lineCoverage`, `missedComplexity`, `severity`.

`delta.baseline` compara siempre con el baseline de `init` (mismo modo y con cobertura), asi el gate mide acumulado y no depende del snapshot anterior.

## Commit y revert

`commit`: `git add -A` (solo `src/**`; `.metrics/` esta excluido) y mensaje:
```
refactor(<ultimo segmento del paquete>): <Clase> - <accion en 6 palabras>

wmc 53->31, fanOut 53->34, cyclo max 9->4, cobertura 0.0%->61.2%
code-metrics iteracion <i>/<N>, baseline <sha>
```
`revert`: `git checkout -- . && git clean -fd` (no toca `.metrics/`, esta ignorado) y `skipped` con motivo y salida del gate resumida.

## Estado e informe

`improve-state.json`: `{branch, baseSha, mode, iterations, startedAt, done:[{fqn, iteration, commit, before, after}], skipped:[{fqn, iteration, reason, at}]}`. `next` excluye `done` y `skipped` de cualquier sesion anterior sobre la misma rama. `IMPROVE-<fecha>.md`: tabla iteracion, clase, accion, antes -> despues, commit o motivo de skip; y la linea de delta final vs baseline.

## Verificacion de la skill

1. Helper: copia temporal de `code-metrics/fixtures/sample-project` con `git init`; `init` crea rama y baseline; `next` devuelve `OrderProcessor`; `gate` sin cambios => falla por "objetivo no mejorado"; romper un test a mano => `gate` falla por tests y `revert` deja el arbol limpio; simular mejora (reducir `complex`) => `gate` pasa y `commit` crea el commit con metricas.
2. Skill completa: `back-auth-service` en `--dry-run` (planes de 3 hotspots) y despues `--iterations 2` real; revisar la rama.
3. Agente limpio siguiendo solo `SKILL.md`, como con `code-metrics`.

## Parada automatica

`next` termina el bucle aunque quede presupuesto cuando el siguiente hotspot es trivial (`score` < `stop.minScore`, default 10, o complejidad no cubierta < `stop.minMissedComplexity`, default 5), tras dos iteraciones seguidas triviales (solo tests en clases que ya cumplian todos los umbrales en el baseline), tras dos descartes seguidos o sin hotspots. El helper marca `trivial` en el log de cada commit a partir del baseline. Modelo del ejecutor: `next` sugiere `sonnet` (solo cobertura, clase pequena), `opus` (metodos sobre umbral o hallazgos de estructura) o `fable` (clase grande con poca cobertura, paquete sensible, modo repair); overrides `model.*` en `config.properties`.

## Fuera de alcance

Push, MR, ejecucion en CI, multi-repo, cambios de contrato externo, subir version de dependencias.
