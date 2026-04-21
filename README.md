<div align="center">

# 🧠 Claude Extensions — Community Collection

**A curated collection of Claude Skills, Agents, Hooks & MCPs for Java & Spring developers**

[![Skills](https://img.shields.io/badge/skills-1-6366f1?style=flat-square)](./skills)
[![Agents](https://img.shields.io/badge/agents-0-8b5cf6?style=flat-square)](./agents)
[![Hooks](https://img.shields.io/badge/hooks-0-ec4899?style=flat-square)](./hooks)
[![MCPs](https://img.shields.io/badge/mcps-0-f59e0b?style=flat-square)](./mcps)
[![License](https://img.shields.io/badge/license-MIT-22c55e?style=flat-square)](./LICENSE)
[![Java](https://img.shields.io/badge/Java-17%2B-f97316?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.x-6db33f?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-0ea5e9?style=flat-square)](./CONTRIBUTING.md)

[Concepts](#-extension-types-explained) · [Skills](#-skills) · [Agents](#-agents) · [Hooks](#-hooks) · [MCPs](#-mcps) · [Install](#-how-to-install) · [Contributing](#-contributing)

</div>

---

## 🗂️ Repository Structure

```
claude-extensions/
├── skills/          ← Knowledge injection — expert context for Claude
├── agents/          ← Autonomous workflows — Claude acts across multiple steps
├── hooks/           ← Event-driven triggers — Claude reacts to specific actions
└── mcps/            ← Model Context Protocol servers — external tool integrations
```

---

## 🧩 Extension Types Explained

Understanding when to use each type is the most important decision. Here's the full picture:

### 🟣 Skills — *"Teach Claude to know"*

A skill is a **markdown document** (`SKILL.md`) that is injected into Claude's context before every conversation. It gives Claude deep, stable knowledge about a specific domain without needing any execution, tools, or external calls.

**Best for:** Framework expertise, version-specific patterns, migration guides, coding conventions, architectural guidelines.

**Not ideal for:** Tasks that require acting on files, calling APIs, or iterating over dynamic data.

```
skills/
└── spring-boot-4-pro/
    └── SKILL.md        ← Claude reads this before answering you
```

> 💡 **Mental model:** A skill is like giving Claude a well-written internal wiki page before the conversation starts. It knows, but it doesn't act.

---

### 🟤 Agents — *"Teach Claude to act"*

An agent is a Claude configuration that **executes multi-step workflows** using tools: reading files, calling APIs, running code, making decisions based on intermediate results, and iterating until a goal is reached.

**Best for:** Automated code analysis, repository migrations, CI/CD integrations, multi-step data processing, anything that requires a loop of reason → act → observe.

**Not ideal for:** Pure knowledge tasks — if Claude just needs to know something, a skill is lighter and faster.

```
agents/
└── spring-migration-agent/
    ├── AGENT.md            ← Goal, tools, constraints, output format
    ├── system-prompt.md    ← System prompt for the agent
    └── tools/              ← Tool definitions (OpenAPI specs, MCP configs)
```

> 💡 **Mental model:** An agent is like a junior developer who follows a runbook. It doesn't just advise — it opens files, runs commands, checks results, and reports back.

---

### 🟡 Hooks — *"Teach Claude to react"*

Hooks are **event-driven triggers** that fire Claude automatically when something happens: a file is saved, a commit is pushed, a PR is opened, a test fails. They connect Claude to your development workflow at specific moments.

**Best for:** Pre-commit code review, auto-generating changelog entries, commenting on PRs, triggering documentation updates when APIs change.

**Not ideal for:** On-demand tasks — hooks are reactive, not proactive.

```
hooks/
└── pr-review-hook/
    ├── HOOK.md             ← Trigger condition and Claude's instructions
    ├── trigger.yml         ← Event definition (GitHub Actions, git hook, etc.)
    └── prompt.md           ← The prompt Claude receives on each trigger
```

> 💡 **Mental model:** A hook is like a CI step that calls Claude. It listens for a specific event in your workflow and fires a Claude prompt automatically when it happens.

---

### 🟠 MCPs — *"Teach Claude to connect"*

MCP (Model Context Protocol) servers are **external tool integrations** that give Claude access to data sources and services: databases, REST APIs, internal tools, file systems, third-party platforms. An MCP server exposes a set of typed tools that Claude can call during a conversation.

**Best for:** Connecting Claude to your company's internal systems, giving Claude live access to a database, wrapping an existing REST API so Claude can query it.

**Not ideal for:** Static knowledge — if the data doesn't change, a skill is simpler.

```
mcps/
└── spring-actuator-mcp/
    ├── MCP.md              ← What this server exposes and how to configure it
    ├── server.ts / .py     ← MCP server implementation
    └── tools/              ← Tool definitions (name, inputs, outputs)
```

> 💡 **Mental model:** An MCP server is like a typed API adapter. Claude calls `get_pod_metrics(podName)` and your MCP server translates that into a real call to your Kubernetes cluster.

---

### When to use which?

| Situation | Best choice |
|---|---|
| "Claude keeps using the wrong Spring Boot version" | **Skill** |
| "I want Claude to review my PRs automatically" | **Hook** |
| "I want Claude to migrate my project from Boot 3 to 4" | **Agent** |
| "I want Claude to query our internal JIRA" | **MCP** |
| "Claude should know our team's coding conventions" | **Skill** |
| "I want Claude to run OpenRewrite and report what changed" | **Agent** |
| "Claude should comment on new issues with triage suggestions" | **Hook** |
| "I want Claude to read live metrics from our Spring Actuator" | **MCP** |

---

## 📚 Skills

Skills inject stable, domain-specific knowledge into Claude before every conversation.

### ☕ Java & Spring Ecosystem

| Skill | Description | Stack | Status |
|---|---|---|---|
| [spring-boot-4-pro](./skills/spring-boot-4-pro/SKILL.md) | Expert in Spring Boot 4.x with the full updated ecosystem | Boot 4 · Framework 7 · Security 7 · Java 17-25 | ✅ Stable |

**Planned skills:**
- [ ] `spring-boot-4-postgres` — PostgreSQL + Spring Data JPA + Hibernate 7 patterns
- [ ] `spring-cloud-northfields` — Spring Cloud 2025.0 deep dive
- [ ] `graalvm-native-boot4` — GraalVM 25 native image with Spring Boot 4
- [ ] `spring-ai` — Spring AI integration patterns
- [ ] `java-25` — Java 25 language features and JVM improvements
- [ ] `spring-modulith` — Modular monolith architecture with Spring Modulith 2.x

---

## 🤖 Agents

Agents execute multi-step autonomous workflows using tools and iteration.

*No agents yet — [contribute the first one!](./CONTRIBUTING.md)*

**Planned agents:**
- [ ] `spring-boot-migrator` — Analyse a project and run OpenRewrite migration from Boot 3.x to 4.x
- [ ] `dependency-auditor` — Scan `pom.xml` / `build.gradle`, detect outdated deps, open PRs
- [ ] `test-coverage-agent` — Identify untested code paths and generate JUnit 6 test stubs

---

## 🪝 Hooks

Hooks fire Claude automatically when a specific event occurs in your workflow.

*No hooks yet — [contribute the first one!](./CONTRIBUTING.md)*

**Planned hooks:**
- [ ] `pr-java-review` — Auto-review Java PRs for Boot 4 patterns, Security 7 compliance, test coverage
- [ ] `commit-changelog` — Generate changelog entries from commit messages on merge to main
- [ ] `openapi-drift-detector` — Trigger Claude when OpenAPI spec changes to update integration tests

---

## 🔌 MCPs

MCP servers give Claude live access to external systems and data sources.

*No MCPs yet — [contribute the first one!](./CONTRIBUTING.md)*

**Planned MCPs:**
- [ ] `spring-actuator-mcp` — Query live health, metrics and env from Spring Boot Actuator endpoints
- [ ] `postgres-schema-mcp` — Expose DB schema and query execution to Claude for SQL assistance
- [ ] `maven-central-mcp` — Real-time dependency version lookups from Maven Central

---

## 🚀 How to Install

### Skills

1. Open [claude.ai](https://claude.ai) → **Settings** → **Skills**
2. Click **+ Add Skill**
3. Copy the raw content of the `SKILL.md` file you want
4. Paste it and save

Claude will auto-activate the skill when your conversation matches its `description` field.

### Agents

Each agent folder contains a `AGENT.md` with setup instructions specific to that agent (Claude Code, Claude.ai Projects, or a custom runner).

### Hooks

Each hook folder contains a `trigger.yml` (GitHub Actions, git hooks, or webhook config) and a `HOOK.md` explaining how to wire it to your repository.

### MCPs

Each MCP folder contains a `MCP.md` with server setup instructions and how to connect it to Claude via Settings → Integrations.

---

## 🛠️ Extension Details

### [spring-boot-4-pro](./skills/spring-boot-4-pro/SKILL.md) · Skill

> Expert guidance for Spring Boot 4.x development and migration from Boot 3.x

**Covers:**
- Full dependency matrix (Spring Framework 7, Security 7, Data 2025.1, Hibernate 7.1, Jackson 3, JUnit 6...)
- Breaking changes from Boot 3.x with before/after code examples
- Native API Versioning, HTTP Service Clients, OpenTelemetry starter
- Spring Security 7 patterns (unified OAuth2 Authorization Server)
- Jackson 3 migration (`com.fasterxml.jackson` → `tools.jackson`)
- JSpecify null-safety, OpenRewrite recipes, modularized starters
- Testcontainers 2.x + `@MockitoBean` / `@MockitoSpyBean`

**Java:** 17 min · 21 LTS recommended · 25 supported  
**Trigger keywords:** `Spring Boot 4`, `Boot 4`, `Spring Framework 7`, `Security 7`, `migrate from 3.x`, `Jackson 3`

---

## 🤝 Contributing

Contributions are very welcome across all four extension types.

### Folder conventions

```
skills/<skill-name>/SKILL.md
agents/<agent-name>/AGENT.md
hooks/<hook-name>/HOOK.md
mcps/<mcp-name>/MCP.md
```

### General guidelines

- **Be specific** — extensions focused on a concrete stack version are more useful than generic ones
- **Use real sources** — base version numbers and APIs on official release notes, not assumptions
- **Include code examples** — before/after patterns are especially valuable for migration content
- **Test it** — install or run the extension yourself before opening a PR
- **Update this README** — add a row to the right table and a detail section below

### PR title convention

```
feat(skill): add spring-cloud-northfields
feat(agent): add spring-boot-migrator
feat(hook): add pr-java-review
feat(mcp): add spring-actuator-mcp
fix(skill): update spring-boot-4-pro to Boot 4.1
```

See [CONTRIBUTING.md](./CONTRIBUTING.md) for the full guide.

---

## 📄 License

MIT © — see [LICENSE](./LICENSE) for details.

Extensions are contributed by the community and maintained collaboratively. Always verify content against official documentation before use in production.

---

<div align="center">

Made with ☕ for the Java & Spring community

**[⭐ Star this repo](../../stargazers)** if you find it useful — it helps others discover it!

</div>
