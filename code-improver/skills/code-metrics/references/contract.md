# Contrato `.metrics/latest.json` (schemaVersion 1.0)

Consumidor principal: el agente mejorador. Todo lo de este fichero lo produce codigo (`scripts/*.java`), nunca el LLM. Esquema formal: `report.schema.json`.

## Ficheros

| Ruta (relativa al repo) | Contenido |
|---|---|
| `.metrics/latest.json` | Ultimo informe. Ruta estable para el bucle. |
| `.metrics/REPORT.md` | Version para humanos + seccion `## Diagnostico` que rellena el agente. No se genera con `--quiet`. |
| `.metrics/REPORT.html` | Informe visual autocontenido (sin CDN ni servidor): tarjetas de resumen con delta, tabla de cumplimiento por metrica (cumple / aviso / incumple, peor valor, recuentos), hotspots, clases, metodos, paquetes, duplicacion y glosario con definicion, motivo y calculo de cada metrica. No se genera con `--quiet`. |
| `.metrics/history/<yyyyMMdd-HHmmss>-<sha>.json` | Snapshots; se conservan los ultimos `history.keep` (30). |
| `.metrics/baseline.json` | Snapshot fijado con `--set-baseline`. |
| `.metrics/config.properties` | Override de umbrales y opciones (lo escribe el humano o el agente si se le pide). |
| `.metrics/work/` | Logs de Maven, `cpd.xml`, `classpath.txt`. Diagnostico de fallos. |

## Bloques de primer nivel

| Bloque | Que contiene |
|---|---|
| `meta` | `repo`, `root`, `modules[]`, `sha`, `branch`, `timestamp` (UTC ISO), `mode` (`full`/`package`/`diff`), `package`, `base`, `changedFiles[]` (solo diff), `tools` (versiones de pmd/jacoco/java y `javaVersionAnalyzed`), `auxClasspath` (bool), `coverageSource` (`reused` informe JaCoCo fresco / `executed` se lanzo la suite / `none`), `durationMs`, `warnings[]`. |
| `thresholds` | Umbrales efectivos (defaults + `config.properties`). |
| `summary` | `classes`, `methods`, `packages`, `linesOfCode`, `critical`, `warn`, `dataClasses`, `coverage` (o `null` + `coverageUnavailableReason`), `duplication` (`ratio` %, `blocks`, `severity`), `cycles`. En `package`/`diff` cuenta solo el ambito, salvo `packages` y `cycles` que son globales. |
| `tests` | `run`, `failures`, `errors`, `skipped`, `durationMs` sumados de surefire/failsafe. `null` si no hay informes. |
| `packages[]` | Todos los paquetes del proyecto: `types`, `abstractTypes`, `ca`, `ce`, `instability` (I), `abstractness` (A), `distance` (D), `coverage`, `severity`, `findings[]`. |
| `packageCycles[]` | Un item por componente fuertemente conexa (grupo de paquetes en ciclo), siempre `critical`. |
| `classes[]` | Todas las clases del ambito, ordenadas por `fqn`, incluidas las sanas. Ver tabla de metricas. |
| `methods[]` | Solo metodos con al menos un hallazgo `warn`/`critical`. Los sanos estan agregados en `classes[].methodStats`. |
| `duplication` | `ratio`, `duplicatedLines`, `totalLines`, `minimumTokens`, `blocks[]` con `occurrences[]` (`file`, `line`, `endLine`). |
| `hotspots[]` | Top `hotspots.limit` (20) del ambito, ordenados por `score`. Excluye `dataClass`. Campos: `rank`, `class` (fqn; la clave se llama `class`, no `fqn`), `score`, `missedComplexity` (null sin cobertura), `wmc`, `lineCoverage` (%, null sin cobertura), `churn`, `reasons[]`, `suggestedAction`. |
| `delta` | `previous` (ultimo snapshot comparable del historico) y `baseline`; `null` cada uno si no existe. Con valor: `comparable`, `mode`, contadores previos, `criticalDelta`, `warnDelta`, `coverageLine`, `added[]`, `removed[]`, `improved[]`, `worsened[]` (clase, severidad antes->despues, score antes->despues). |

## Metricas

### Metodo (`methods[]`, y `classes[].methodStats` agregado)

| Campo | Fuente | Umbral warn / critical |
|---|---|---|
| `cyclo` | PMD CYCLO | 10 / 20 |
| `cognitive` | PMD COGNITIVE_COMPLEXITY | 15 / 25 |
| `npath` | PMD NPATH | 200 / 1000 |
| `loc` | PMD LINES_OF_CODE | 50 / 100 |
| `params` | aridad | 5 / 7 |
| `nesting` | propio: profundidad maxima de if/for/foreach/while/do/switch/try; `else if` no suma; lambdas y ternarios no cuentan | 3 / 5 |
| `ncss` | PMD NCSS | informativo |
| `coverage` | JaCoCo por metodo (emparejado por nombre y rango de lineas) | informativo |

`id` = `fqn#nombre/aridad` (sufijo `#2`, `#3` para sobrecargas de igual aridad). Es la clave para seguir un metodo entre ejecuciones; un rename lo convierte en `removed` + `added`.

### Clase (`classes[]`)

| Campo | Fuente | Umbral warn / critical |
|---|---|---|
| `wmc` | PMD WEIGHED_METHOD_COUNT (suma de cyclo) | 50 / 100 (no aplica a `dataClass`) |
| `loc` | PMD LINES_OF_CODE | 500 / 1000 (no aplica a `dataClass`) |
| `fanOut` | PMD FAN_OUT: tipos distintos referenciados, incluidos externos (SDKs, Spring); aprox. CBO. Las `@Configuration` y adaptadores de SDK lo disparan por diseno: excluirlas con `exclude` o subir el umbral si no interesan | 20 / 30 |
| `coverage.line` / `coverage.branch` | JaCoCo | <80 / <60 y <70 / <50, solo si `wmc >= coverage.class.minWmc` (10) y no `dataClass` |
| `tcc`, `woc`, `noam`, `nopa`, `atfd`, `ncss` | PMD | informativos |
| `dit` | propio sobre tipos resueltos de PMD (necesita classpath auxiliar para superclases externas) | informativo |
| `rfc` | propio: metodos declarados + nombres distintos de metodos invocados | informativo |
| `churn` | commits que tocan el fichero en `churn.days` (90) anclados a la fecha del HEAD | informativo |
| `dataClass` | `noam / methodsCount >= dataClass.noamRatio` (0.8) y `woc <= dataClass.woc` (0.2) | marca; unico hallazgo `dataClass` con severidad `ok` |
| `hotspotScore` | ver formula | ranking |
| `severity` | peor de sus hallazgos y de los de sus metodos | `ok` / `warn` / `critical` |

Excluidas siempre: clases anonimas, tipos con anotacion `@Generated`, clases `*Application` con `main`, y las rutas de `exclude` (globs relativos al repo, separados por comas). Tests solo con `includeTests=true`.

### Paquete (`packages[]`)

Grafo construido con los `import` entre paquetes del propio proyecto (los externos no cuentan). `ca` = paquetes del proyecto que lo importan, `ce` = paquetes del proyecto que importa, `I = ce/(ca+ce)`, `A = abstractTypes/types`, `D = |A + I - 1|`. Umbral de `distance`: 0.5 / 0.7, aplicado solo si `types >= package.minTypes` (5), porque un paquete de 1-2 clases concretas y estables da D=1 por construccion. Ciclos = componentes fuertemente conexas (Tarjan) de tamano >= 2.

### Duplicacion

CPD con `cpd.minimumTokens` (80), ignorando anotaciones. `ratio` = lineas de todas las copias menos la primera / lineas totales analizadas, en %. Umbral 3 / 8.

## Hotspot

```
score = base x (1 + log2(1 + churn))
base  = coverage.missedComplexity   si hay cobertura
      = wmc                         si no la hay
```
`missedComplexity` es el contador COMPLEXITY "missed" de JaCoCo: ramas ciclomaticas que ningun test ejecuta. Las `dataClass` no puntuan. `reasons[]` justifica el score; `suggestedAction` es la primera accion aplicable.

## `suggestedAction` por hallazgo

| metric | Accion |
|---|---|
| `cyclo` | Extraer metodos por rama; sustituir cadenas if/else o switch por polimorfismo o mapa de estrategias |
| `cognitive` | Reducir anidamiento y ramas: guard clauses, extraer metodos con nombre de intencion |
| `npath` | Dividir el metodo: cada bloque de decisiones independiente a su propio metodo |
| `loc` (metodo) | Dividir en metodos de una sola responsabilidad |
| `params` | Agrupar parametros en un record/objeto de parametros o usar builder |
| `nesting` | Aplanar con guard clauses y retornos tempranos; extraer el bloque interno |
| `loc` (clase) | Descomponer por responsabilidad (SRP): extraer colaboradores |
| `wmc` | Clase con demasiada logica: repartir metodos entre clases cohesionadas |
| `fanOut` | Reducir dependencias directas: fachada, agrupar colaboradores o invertir la dependencia |
| `coverage.line` / `coverage.branch` | Anadir tests empezando por la complejidad no cubierta / cubrir ramas no ejercitadas |
| `dataClass` | Candidata a record o Lombok; sin logica que refactorizar |
| `distance` | Revisar abstraccion/estabilidad del paquete |
| ciclo | Mover las clases compartidas a un paquete comun o invertir la dependencia con una interfaz |
| duplicacion | Extraer el bloque duplicado a un metodo o clase compartida |

## Delta

`delta.previous` se elige como el snapshot mas reciente del historico con el mismo `mode`, `package`, `base` y la misma disponibilidad de cobertura (`comparable: true`). Si no existe ninguno pero hay un `latest.json` anterior, se usa ese con `comparable: false` (contadores no comparables; la linea impresa lo avisa). En la primera ejecucion `previous` es `null`. `improved`/`worsened` comparan por clase: baja/sube de severidad, o mismo nivel y `hotspotScore` menor/mayor.

## `config.properties`: claves y defaults

```
method.cyclo.warn=10          method.cyclo.critical=20
method.cognitive.warn=15      method.cognitive.critical=25
method.npath.warn=200         method.npath.critical=1000
method.loc.warn=50            method.loc.critical=100
method.params.warn=5          method.params.critical=7
method.nesting.warn=3         method.nesting.critical=5
class.loc.warn=500            class.loc.critical=1000
class.wmc.warn=50             class.wmc.critical=100
class.fanOut.warn=20          class.fanOut.critical=30
coverage.line.warn=80         coverage.line.critical=60
coverage.branch.warn=70       coverage.branch.critical=50
coverage.class.minWmc=10
package.distance.warn=0.5     package.distance.critical=0.7
package.minTypes=5
duplication.ratio.warn=3      duplication.ratio.critical=8
dataClass.woc=0.2             dataClass.noamRatio=0.8
churn.days=90
cpd.minimumTokens=80
hotspots.limit=20
history.keep=30
includeTests=false
exclude=                      # globs separados por comas, p.ej. **/generated/**,**/*MapperImpl.java
diff.base=origin/develop,develop,master,main
jacoco.version=0.8.14         # solo si el pom no declara jacoco-maven-plugin
```
