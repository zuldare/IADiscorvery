# Plantilla del prompt para el subagente `code-improver`

Referencia de lo que genera `Improve.java prompt --repo <repo> --mode <normal|dry-run|repair> [--gate-output "..."]`. El orquestador usa ese subcomando, no rellena la plantilla a mano. `{{codeMetricsDir}}` y `{{simpleName}}` los aporta `next`.

```
Iteracion {{iteration}}/{{budget}} del bucle code-improve. Modo: {{mode}}.

Repo: {{repo}}
Trabaja desde esa raiz. Lee primero {{repo}}/CLAUDE.md si existe.

Clase objetivo: {{fqn}}
Fichero: {{file}}
Accion sugerida por code-metrics: {{action}}
Motivos: {{reasons}}

Metricas actuales de la clase (JSON de code-metrics):
{{classJson}}

Metodos por encima de umbral:
{{flaggedMethodsJson}}

Definiciones y umbrales: {{codeMetricsDir}}/references/contract.md

{{modeInstructions}}

Idioma: todo el codigo que escribas o modifiques en src/ (clases, tests, nombres, comentarios, Javadoc, @DisplayName) va en ingles. El plan y el resumen, en espanol.

Termina con el resumen en el formato obligatorio de tu definicion. No hagas commit.
```

## `{{modeInstructions}}` por modo

- `normal`:
  ```
  Ejecuta el orden de trabajo completo. Plan en {{repo}}/.metrics/improve/{{iteration}}-{{simpleName}}.md.
  ```
- `dry-run`:
  ```
  MODO DRY-RUN: no edites ningun fichero de src/. Solo lee, analiza y escribe el plan en
  {{repo}}/.metrics/improve/{{iteration}}-{{simpleName}}.md. Devuelve el resumen con resultado: ok y los
  movimientos que HARIAS.
  ```
- `repair`:
  ```
  MODO REPAIR: tu iteracion anterior sobre esta clase no paso el gate. Salida del gate:
  {{gateOutput}}
  Arregla exactamente eso (tests rotos o metrica empeorada) sin ampliar el alcance. Si no es
  arreglable en un paso, devuelve resultado: skipped con el motivo.
  ```
