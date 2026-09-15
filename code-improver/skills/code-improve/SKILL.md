---
name: code-improve
description: Bucle autonomo que reduce los hotspots de code-metrics en un proyecto Java/Maven, una clase por iteracion, con gate y un commit por clase en rama propia. Solo por invocacion humana.
disable-model-invocation: true
---

# code-improve

Orquesta el bucle `init -> prompt -> ejecutor -> gate -> commit | reparar | revert -> report`. Toda decision de que entra en la rama la toma el helper `scripts/Improve.java` (git, estado, gate); el subagente `code-improver` solo edita codigo; tu, como orquestador, mueves datos entre ambos y hablas con el humano. No edites codigo del repo ni ejecutes git directamente: todo lo que necesitas lo devuelve el helper.

`<skill>` = directorio de esta skill. En Windows usa rutas `C:/...` en `--repo`. Requiere la skill `code-metrics` instalada al lado (`<skill>/../code-metrics`) con su `lib/` descargado (`bash <skill>/../code-metrics/scripts/bootstrap.sh`). Todos los comandos son `java <skill>/scripts/Improve.java <subcomando> --repo <repo> ...` y devuelven JSON; anade `2>/dev/null` para silenciar los warnings de compilacion de javac.

## Argumentos

`/code-improve --repo <ruta> [--iterations N] [--branch <nombre>] [full | package <pkg> | diff [<base>]] [--dry-run]`. Defaults: 5 iteraciones, rama `feature/refactor-metrics-<yyyyMMdd>`, `full`, modo normal. El modo y `--branch` se pasan tal cual a `init`; si el humano no los indico, omitelos. La rama se crea desde la rama en la que este el repo: si el humano pide partir de otra (p. ej. `develop`), pidele que haga el checkout y el pull antes, o hazlo tu solo si te lo indica explicitamente.

## Pasos

1. **Init**: `init --repo <repo> --iterations <N> [<modo>] [--dry-run]`.
   Fija rama `feature/refactor-metrics-<fecha>` (o sigue en la actual si ya es `feature/refactor-metrics-*`), excluye `target/` y `.metrics/` en `.git/info/exclude`, mide con cobertura y guarda el baseline. Si devuelve `error` (arbol sucio, sin git, tests fallando en el baseline), muestralo y para.
   Muestra al humano `branch`, `baselineLine`, `hotspots`, N y modo, y pide confirmacion **una sola vez**. Sin un si explicito, no sigas.
2. **Bucle**, hasta que `next` devuelva `done: true`:
   1. `next --repo <repo>` -> candidato (`iteration`, `fqn`, `simpleName`, `action`, `reasons`, `class`, `flaggedMethods`, `remaining`, `suggestedModel`, `suggestedModelReason`, `suggestedModelRepair`) o `{done: true, reason}`. El modelo lo elige el helper: `sonnet` para iteraciones de solo cobertura en clases pequenas, `opus` cuando hay metodos sobre umbral o hallazgos de estructura, `fable` para clases grandes con poca cobertura o paquetes sensibles (seguridad, tokens, transacciones). Overrides en `.metrics/config.properties`: `model.tests`, `model.refactor`, `model.risk`, `model.riskPackages`.
   2. `prompt --repo <repo> --mode <normal|dry-run>` -> texto ya relleno. Lanza `Agent` con `subagent_type: code-improver` (si esta instalado como plugin, con prefijo: `code-quality-loop:code-improver`), `model: <suggestedModel>` y ese texto como prompt. Si la herramienta responde `Agent type 'code-improver' not found` (agente instalado en esta misma sesion), usa `subagent_type: general-purpose`, `model: opus`, anteponiendo el cuerpo de `~/.claude/agents/code-improver.md`. Espera su resumen.
   3. **Dry-run**: `record-plan --target <fqn> --iteration <i> --summary "<movimientos en una linea>"` y vuelve a 2.1.
   4. Resumen con `resultado: skipped`: `revert --target <fqn> --iteration <i> --model <modelo usado> --reason "<motivo_skip>"` y vuelve a 2.1.
   5. `gate --target <fqn>`. Tarda lo que tarde la suite (segundos a minutos). Devuelve `passed`, `reasons`, `tests`, `line`, `before`, `after`.
   6. `passed: true` -> `commit --target <fqn> --iteration <i> --model <modelo usado> --summary "<movimiento principal en <= 8 palabras>"`. Si devuelve `error` (ficheros prohibidos: pom, yml, migraciones, target), `revert` con ese motivo.
   7. `passed: false` -> una unica reparacion: `prompt --mode repair --gate-output "<reasons y tests del gate>"`, `Agent` de nuevo con `model: <suggestedModelRepair>`, `gate` de nuevo. Pasa -> `commit`; falla -> `revert --reason "<reasons>"`.
   8. Cuenta al humano en una linea el resultado (`commit abc1234: wmc 38->22, cobertura 0->100%` o `skipped: motivo`) y sigue.
3. **Report**: `report --repo <repo>` -> `path` del `IMPROVE-*.md`, `branch`, `gitLog[]`, contadores y delta acumulado. Responde con la rama, los commits de `gitLog`, la tabla del informe, el delta acumulado y lo `skipped` con motivo. Recuerda que no hay push.

## Cuando esta hecho: parada automatica

`next` devuelve `done: true` y el bucle termina, aunque quede presupuesto, cuando se cumple cualquiera de estas condiciones. Cuentalas al humano como "refactor terminado", no como fallo:
- El siguiente hotspot tiene `score` < `stop.minScore` (10) o complejidad no cubierta < `stop.minMissedComplexity` (5): lo que queda es trivial.
- Dos iteraciones seguidas han sido triviales: solo tests sobre clases que ya cumplian todos los umbrales en el baseline.
- Dos iteraciones seguidas descartadas (`skipped`).
- No quedan hotspots.
Ambos minimos se ajustan en `.metrics/config.properties`. Cuando el bucle para por estas causas, lo que sigue es trabajo humano: revisar y trocear el MR por areas, abrir tickets con los hallazgos legacy de `.metrics/improve/*.md`, resolver ciclos de paquetes (exigen decision de diseno) y poner `code-metrics diff` como gate en las PR. El bucle se relanza cuando aparezcan hotspots nuevos, no como rutina.

## Idioma del codigo

Todo lo que el ejecutor escribe en `src/` (clases, tests, nombres, comentarios, Javadoc, `@DisplayName`) va en ingles. Si el resumen del ejecutor o el diff muestran espanol en codigo, relanza en modo `repair` con `--gate-output "codigo o comentarios en espanol en <ficheros>"` antes del gate. Planes, informes y mensajes de commit siguen en espanol.

## Contrato de exito del gate

Suite verde (`tests.failures + errors == 0`), la clase objetivo en `delta.baseline.improved` o `removed`, ninguna clase que existiera en el baseline en `worsened`, y `summary.critical` sin subir. El helper lo evalua; tu solo lees `passed` y `reasons`.

## Estado

`.metrics/improve-state.json` (rama, baseline, `done`, `skipped`, `planned`, `log`). Una sesion posterior sobre la misma rama continua donde se quedo: `init` conserva el estado si la rama coincide, y borra `planned` cuando se pasa de dry-run a real. `.metrics/improve/<i>-<Clase>.md` guarda el plan de cada iteracion; `prompt` lo referencia si existe.

## Errores frecuentes

| Sintoma | Causa y salida |
|---|---|
| `init` -> `Arbol de trabajo con cambios` | Hay cambios sin commitear. Que el humano commitee o descarte; no lo hagas tu. |
| `init` -> `El baseline no tiene cobertura` | La suite falla o no genera JaCoCo. Arreglar la suite antes; el gate no funcionaria. |
| `gate` -> `code-metrics fallo (rc != 0)` | Ver `.metrics/work/mvn-test.log`; suele ser compilacion rota por el ejecutor. Reparar una vez, luego revert. |
| `gate` -> `objetivo no mejorado ni eliminado` | El refactor no movio la metrica que puntua (missedComplexity, wmc, fanOut). Revert; el ejecutor ataco lo equivocado. |
| `gate` -> `clases preexistentes empeoradas` | El ejecutor movio complejidad a otra clase existente sin tests. Reparar anadiendo tests o revert. |
| `commit` -> `Ficheros prohibidos` | Se toco pom/yml/migraciones o hay artefactos de build. Revert siempre. |
| El ejecutor devuelve `skipped` con `fanOut` en `@Configuration` | Correcto: es fan-out por diseno. Sugerir al humano `exclude=**/config/**` en `.metrics/config.properties`. |
| `warning: [unchecked]` en stderr | Ruido de javac al compilar el helper; no es error. |
