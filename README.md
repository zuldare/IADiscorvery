<div align="center">

# 🧠 Claude Skills — Community Collection

**A curated collection of Claude skills for Java & Spring developers**

[![Skills](https://img.shields.io/badge/skills-1-6366f1?style=flat-square&logo=data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI+PHBhdGggZmlsbD0id2hpdGUiIGQ9Ik0xMiAyQTEwIDEwIDAgMCAwIDIgMTJhMTAgMTAgMCAwIDAgMTAgMTAgMTAgMTAgMCAwIDAgMTAtMTBBMTAgMTAgMCAwIDAgMTIgMm0tMiAxNWwtNS01IDEuNDEtMS40MUwxMCAxNC4xN2w3LjU5LTcuNTlMMTkgOGwtOSA5eiIvPjwvc3ZnPg==)](./skills)
[![License](https://img.shields.io/badge/license-MIT-22c55e?style=flat-square)](./LICENSE)
[![Java](https://img.shields.io/badge/Java-17%2B-f97316?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.x-6db33f?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-0ea5e9?style=flat-square)](./CONTRIBUTING.md)

[What are Skills?](#-what-are-claude-skills) · [Browse Skills](#-available-skills) · [How to Install](#-how-to-install) · [Contributing](#-contributing)

</div>

---

## 🤔 What are Claude Skills?

[Claude Skills](https://support.claude.ai) are custom instruction sets that extend Claude's expertise in specific domains. Each skill is a `SKILL.md` file that can be installed in Claude.ai to give Claude deep, up-to-date knowledge about a particular technology stack, workflow, or framework.

Think of them as **expert personas on demand** — instead of prompting Claude with context every time, you install a skill once and Claude knows exactly what framework versions you're using, what patterns to follow, and what pitfalls to avoid.

```
skills/
└── spring-boot-4-pro/
    └── SKILL.md       ← Install this in Claude.ai
```

---

## 📦 Available Skills

### ☕ Java & Spring Ecosystem

| Skill | Description | Stack | Status |
|---|---|---|---|
| [spring-boot-4-pro](./skills/spring-boot-4-pro/SKILL.md) | Expert in Spring Boot 4.x with the full updated ecosystem | Boot 4 · Framework 7 · Security 7 · Java 17-25 | ✅ Stable |

---

## 🚀 How to Install

### Option A — Claude.ai UI (recommended)

1. Open [claude.ai](https://claude.ai) → **Settings** → **Skills**
2. Click **+ Add Skill**
3. Copy the raw content of the `SKILL.md` you want
4. Paste it and save

### Option B — Direct link

Click the skill name in the table above → copy the raw file content → paste into Claude.ai Skills settings.

---

## 🧩 Skill Structure

Every skill in this repo follows the same layout:

```
skills/
└── <skill-name>/
    ├── SKILL.md          ← Main skill file (required)
    └── resources/        ← Optional supplementary files
        ├── examples/
        └── references/
```

### Anatomy of a SKILL.md

```markdown
---
name: skill-name
description: When Claude should activate this skill and what it does.
             The more precise, the better the auto-triggering.
---

## Core content
Instructions, patterns, code examples, version tables...
```

The `description` field is the trigger mechanism — Claude reads it to decide when to activate the skill automatically.

---

## 🛠️ Skill Details

### [spring-boot-4-pro](./skills/spring-boot-4-pro/SKILL.md)

> Expert guidance for Spring Boot 4.x development and migration from Boot 3.x

**Covers:**
- Full dependency matrix (Spring Framework 7, Security 7, Data 2025.1, Hibernate 7.1, Jackson 3, JUnit 6...)
- Breaking changes from Boot 3.x with before/after code examples
- Native API Versioning, HTTP Service Clients, OpenTelemetry starter
- Spring Security 7 patterns (unified OAuth2 Authorization Server)
- Jackson 3 migration (`com.fasterxml.jackson` → `tools.jackson`)
- JSpecify null-safety integration
- OpenRewrite automated migration recipes
- Modularized starters and test dependency changes
- Testcontainers 2.x + `@MockitoBean` / `@MockitoSpyBean`

**Java:** 17 min · 21 LTS recommended · 25 supported  
**Trigger keywords:** `Spring Boot 4`, `Boot 4`, `Spring Framework 7`, `Security 7`, `migrate from 3.x`, `Jackson 3`

---

## 🤝 Contributing

Contributions are very welcome! This collection grows with the community.

### Adding a new skill

1. Fork this repository
2. Create a folder under `skills/<your-skill-name>/`
3. Add a `SKILL.md` following the structure above
4. Update the **Available Skills** table in this README
5. Open a Pull Request with a short description of what the skill covers

### Guidelines

- **Be specific** — skills focused on a concrete stack version are more useful than generic ones
- **Use real sources** — base version numbers and APIs on official release notes, not assumptions
- **Include code examples** — before/after patterns are especially valuable for migration skills
- **Keep it concise** — under 500 lines is the sweet spot; use `resources/` for supplementary content
- **Test it** — install the skill yourself and verify Claude behaves as expected

### What makes a good skill?

| ✅ Good | ❌ Avoid |
|---|---|
| Specific stack versions (`Spring Boot 4.0`, `Hibernate 7.1`) | Vague scopes ("Java backend") |
| Breaking change tables with before/after | Outdated version numbers |
| Official links as sources | Assumptions without verification |
| Trigger description that matches how devs phrase questions | Overly broad description |

---

## 📋 Roadmap

Skills planned or in progress:

- [ ] `spring-boot-4-postgres` — PostgreSQL + Spring Data JPA 3.x + Hibernate 7 patterns
- [ ] `spring-cloud-northfields` — Spring Cloud 2025.0 deep dive
- [ ] `graalvm-native-boot4` — GraalVM 25 native image with Spring Boot 4
- [ ] `spring-ai` — Spring AI integration patterns
- [ ] `java-25` — Java 25 language features and JVM improvements

Have a skill you'd like to see? [Open an issue](../../issues/new) and describe what it should cover.

---

## 📄 License

MIT © — see [LICENSE](./LICENSE) for details.

Skills are contributed by the community and maintained collaboratively. Always verify skill content against official documentation before use in production.

---

<div align="center">

Made with ☕ for the Java & Spring community

**[⭐ Star this repo](../../stargazers)** if you find it useful — it helps others discover it!

</div>
