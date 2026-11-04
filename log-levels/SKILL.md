---
name: log-levels
description: Criterio de niveles y contenido de los logs del monolito (ERROR/WARN/INFO/DEBUG/TRACE, MDC, qué se puede escribir). Úsala al añadir o cambiar un log.*, al revisar un PR que toca logs, o cuando pidan auditar o revisar los logs del proyecto.
---

# Niveles de log

El nivel de `com.miraiadvisory.mat` es **DEBUG en todos los entornos, prod incluido**. Por eso todo lo que se escribe hasta DEBUG llega a CloudWatch y a OpenSearch, y lo voluminoso baja a TRACE. Cómo se leen los logs y qué campos llevan: sección «Logs» de `OBSERVABILIDAD.md`.

## El MDC ya lleva el contexto

Cada línea lleva ya `requestId`, `path`, `url`, `user`, `businessUnit`, `request_response_status`, `traceId` y `spanId`. El trabajo asíncrono lleva además `executionId` o `uploadKey` (BACK-388). El mensaje describe **solo el hecho**: `Borrado client behaviour 45`, sin `by user {}` ni la BU.

El contexto de los hilos asíncronos, SQS y `@Scheduled` lo propaga la infraestructura de BACK-388. El código de negocio se limita a escribir sus líneas; deja el `MDC.put`/`MDC.clear` a esa infraestructura.

## Qué nivel

| Nivel | Cuándo | Forma |
|---|---|---|
| **ERROR** | Fallo que el sistema no recupera: la operación termina mal. | Excepción como último argumento, para que salga el stack: `log.error("No se pudo lanzar la ejecución {}", id, ex)`. |
| **WARN** | Algo anómalo que se recupera, o una excepción inesperada que se decide ignorar. | Con la causa (`ex` como último argumento), no solo `ex.getMessage()`. |
| **INFO** | Eventos de negocio en escrituras (crear, modificar, borrar, lanzar) y resúmenes de procesos (importaciones, lotes, ejecuciones). La línea de acceso por petición ya la escribe `RequestLogContextFilter`. Las lecturas no añaden INFO. | `<Acción> <entidad> <id> [datos clave]`: `Creado ajuste regulatorio 123 (plan 7)`, `Importadas 340 filas de balance mapping (2 errores)`. |
| **DEBUG** | Decisiones y ramas internas («se omite X porque Y»), el resumen de un bucle (contadores, duración) y el progreso de un bucle largo. | Una línea por decisión o por bucle, nunca una por elemento; en bucles largos, además, una de progreso cada N iteraciones (ver abajo). |
| **TRACE** | Lo que se repite por cada elemento de un bucle: una fila de Excel, una coincidencia de fórmula, cada curva o behaviour procesado. | Siempre acompañado de la línea DEBUG de resumen del bucle. |

## Bucles largos: línea de progreso

Un bucle que puede durar (filas de un fichero, puntos de una curva, elementos de un lote) escribe cada **N iteraciones** (100 por defecto; súbelo si salen más de unas decenas de líneas) una línea DEBUG que diga por dónde va, para que no parezca que se ha muerto:

```java
for (Row row : sheet) {
    if (row.getRowNum() > 0 && row.getRowNum() % PROGRESS_EVERY == 0) {
        log.debug("Balance mapping {}: procesando la fila {}", idBalance, row.getRowNum());
    }
    log.trace("Row number -> {}", row.getRowNum());
    ...
}
log.debug("Balance mapping {}: {} filas leídas, {} aplicadas", idBalance, total, applied);
```

Dice qué se procesa y por dónde va (`procesando la fila 4300`, `procesando el punto 1200 de 5000`). Con el total conocido, inclúyelo.

## Qué se escribe

- **Ids**, no objetos: `volatility {}` con `dto.id()`, nunca el DTO, la entidad, el cuerpo de la petición ni una colección entera.
- Contraseñas, tokens, cookies y listas de permisos o authorities no aparecen en ningún nivel.
- Parámetros con `{}` (`log.info("Borrado {} {}", tipo, id)`), nunca concatenación con `+`.
- Todo pasa por SLF4J: el logger `log` de la clase, en vez de `System.out`/`System.err` o `printStackTrace()`.

## Auditar el proyecto

Se ejecuta solo cuando lo pidan. Es de solo lectura: se informa y no se cambia código salvo que lo pidan.

1. **Barrido** sobre `src/main/java`. Cada grep da candidatos, no culpables: confirma cada uno leyendo el código.
   ```bash
   S=src/main/java
   # DEBUG/INFO dentro de un bucle (mira las 12 líneas anteriores)
   grep -rnE 'log\.(debug|info)\(' $S | while IFS=: read f n _; do s=$((n>12?n-12:1)); sed -n "${s},${n}p" "$f" | grep -qE '^\s*(for ?\(|while ?\(|.*\.forEach\()' && echo "$f:$n"; done
   # Objetos volcados
   grep -rnE 'log\.\w+\(.*(dto|Dto|request|entity|Entity|authorities|roles|password|token)\b[^.(]' $S
   # Excepción reducida a su mensaje
   grep -rnE 'log\.(debug|info|warn)\(.*\.getMessage\(\)' $S
   # Contexto repetido
   grep -rniE 'log\.\w+\(".*(by user|for user|usuario|business unit)' $S
   # Fuera de SLF4J y concatenación
   grep -rnE 'System\.(out|err)\.print|printStackTrace\(' $S
   grep -rnE 'log\.\w+\("[^"]*"\s*\+' $S
   # ERROR sin excepción (revisar si hay una en el ámbito)
   grep -rnE 'log\.error\("[^"]*"(, [^,)]+)*\);' $S
   ```
2. **Lectura**: los módulos con escrituras y sin INFO también incumplen la regla de INFO. Localízalos con un recuento de `log.info` por módulo frente a sus `@PostMapping`/`@PutMapping`/`@DeleteMapping`/`@PatchMapping`.
3. **Informe**, agrupado por módulo y con todas las líneas confirmadas, una por fila:

   | Fichero:línea | Regla incumplida | Propuesta |
   |---|---|---|
   | `BalanceMappingFilesService.java:196` | DEBUG por elemento de bucle | TRACE, y DEBUG `Procesadas {} filas en {} ms` tras el bucle |

   Termina con el total por regla.
