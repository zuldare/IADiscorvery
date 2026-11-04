---
name: code-metrics
description: Use when asked to measure a Java/Maven project's complexity (cyclomatic, cognitive, NPath), class coupling/cohesion, package cycles, test coverage, duplication or hotspots; when deciding what to refactor first; or when verifying whether a change improved or worsened those metrics. Also the measurement step of the iterative code-improver loop. Read-only: measures and diagnoses, never edits code.
---

# code-metrics

Mide con herramientas deterministas (PMD 7 como libreria, CPD, JaCoCo, git) y deja un contrato JSON estable en `.metrics/latest.json` para que otro agente refactorice. El agente orquesta, lee e interpreta; nunca calcula metricas a ojo ni toca codigo ni pom.

`<skill>` = directorio de esta skill. En Windows, escribir `<skill>` y `--repo` con ruta estilo `C:/Users/...`, nunca `/c/Users/...`: Git Bash no traduce el glob de `-cp` y la compilacion falla con `package net.sourceforge.pmd does not exist`.

## Pasos

1. **Bootstrap** (idempotente, solo descarga si falta `lib/`):
   ```bash
   bash <skill>/scripts/bootstrap.sh
   ```
2. **Medir** desde cualquier cwd, con la raiz del repo Maven en `--repo`:
   ```bash
   java --enable-native-access=ALL-UNNAMED -cp "<skill>/lib/*" <skill>/scripts/CodeMetrics.java --repo <repo> [modo] [flags]
   ```
   | Modo | Efecto |
   |---|---|
   | `full` (default) | Todo el proyecto. Alimenta al agente mejorador. |
   | `package <pkg>` | Clases, metodos y hotspots solo de ese paquete y subpaquetes. Paquetes y ciclos siguen siendo globales. |
   | `diff [<base>]` | Solo ficheros cambiados respecto a `base` (default: `origin/develop`, `develop`, `master`, `main`, el primero que exista) mas los no commiteados. |

   | Flag | Efecto |
   |---|---|
   | `--coverage` | Fuerza ejecutar la suite con JaCoCo aunque el informe este fresco. |
   | `--skip-coverage` | Sin cobertura: analisis estatico + CPD (~10 s en 2.500 clases). |
   | `--with-it` | Incluye tests de integracion (`verify`). |
   | `--quiet` | Solo JSON e historico, sin `REPORT.md` ni `REPORT.html`; imprime una linea de delta. Sin `--coverage`, no ejecuta tests. |
   | `--set-baseline` | Guarda este snapshot como `.metrics/baseline.json` para el `delta.baseline`. |
   | `--print <seccion>` | No analiza: imprime un bloque de `latest.json`. `brief` (summary, hotspots, warnings, delta, tests), cualquier clave de primer nivel, `class:<fqn>` o `method:<id>`. |

   Sin flags: reutiliza `target/site/jacoco/jacoco.xml` si es mas reciente que `src/`; si no, ejecuta `mvn test` con el agente JaCoCo por coordenadas completas (el pom no se modifica). `meta.coverageSource` dice que paso: `reused`, `executed` o `none`. Tests fallando = cobertura `unavailable`, el resto se entrega.

   La linea impresa tiene la forma `critical 12->10 | warn 45->44 | coverage 71.2->71.8% | cycles 1 | dup 0.5% | improved 3 worsened 0 | hotspots: A(12.3), B(9.0)`. En la primera ejecucion no hay `a->b` ni `improved/worsened` porque no existe snapshot previo.
3. **Leer** con `--print brief` primero; despues `--print class:<fqn>` o `--print method:<id>` para el detalle. El JSON completo puede superar 1 MB: no cargarlo entero en contexto. Claves: `classes[].fqn`, `methods[].id`, `hotspots[].class`. Campos, umbrales y formulas: `references/contract.md`.
4. **Diagnosticar** (solo sin `--quiet`): en `.metrics/REPORT.md`, sustituir la linea que empieza por `<!-- DIAGNOSTICO_PENDIENTE` por una opinion breve por cada uno del top 10 de `hotspots` (que responsabilidades mezcla, que acoplamiento explica el fan-out, que riesgo tiene sin tests). Marcar el texto como opinion; los numeros del informe no se editan.
5. **Responder** con: la linea de delta, los 5 primeros hotspots con su `suggestedAction`, `meta.warnings` si no esta vacio, y la ruta de `.metrics/REPORT.html` (informe visual autocontenido con estado cumple/aviso/incumple por metrica y glosario; se abre en el navegador sin servidor). `delta.previous` es `null` en la primera ejecucion; si existe y `comparable` es `false`, decirlo: la comparacion es entre modos o disponibilidad de cobertura distintos.

## Bucle con el agente mejorador

Antes de empezar: `full --set-baseline`. Tras cada cambio: `--quiet` (estatico, segundos). En hitos: `--quiet --coverage`. La linea impresa y `delta.baseline` dicen si el cambio mejoro. `hotspots[0]` es siempre el siguiente objetivo.

## Configuracion por proyecto

`.metrics/config.properties` en el repo sobreescribe cualquier clave de `references/contract.md` (umbrales, `exclude` globs, `includeTests`, `churn.days`, `cpd.minimumTokens`, `diff.base`). `.metrics/` se anade a `.git/info/exclude`, nunca a `.gitignore`.

## Verificacion de la skill

Tras cambiar `scripts/` o subir la version de PMD en `scripts/versions.properties`:
```bash
java --enable-native-access=ALL-UNNAMED -cp "<skill>/lib/*" <skill>/scripts/SelfTest.java
```
Analiza `fixtures/sample-project` (metricas conocidas) y compara con `fixtures/expected.json`. Debe terminar en `SELFTEST OK`.

## Errores frecuentes

| Sintoma | Causa y salida |
|---|---|
| 41 errores `package net.sourceforge.pmd does not exist` | Ruta `/c/...` en `-cp` bajo Git Bash. Usar `C:/...`. |
| `No hay pom.xml en ...` | `--repo` no apunta a la raiz del reactor Maven. |
| `mvn test rc=1` en avisos y cobertura `unavailable` | Suite fallando o Docker/Testcontainers no disponible. Ver `.metrics/work/mvn-test.log`; usar `--skip-coverage` para seguir midiendo. |
| Aviso `classpath auxiliar no disponible` | `.m2` sin las dependencias (offline). DIT y fan-out solo ven tipos del proyecto; el resto de metricas no cambia. |
| Aviso `churn: 0 commits` | Repo sin commits en la ventana (anclada a la fecha del HEAD, no a hoy). El factor churn vale 1. |
| Hotspots llenos de entidades/DTOs | No estan marcadas `dataClass`: ajustar `dataClass.woc` y `dataClass.noamRatio` en `config.properties`. |
| `@Configuration` en el top de hotspots con `fanOut` critical | `fanOut` cuenta tipos externos (SDKs, Spring). Es fan-out por diseno: excluir con `exclude=**/config/**` o subir `class.fanOut.*`. |
