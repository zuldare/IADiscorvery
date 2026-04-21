# Contributing to Claude Skills

Thank you for wanting to contribute! This guide covers everything you need to add a new skill or improve an existing one.

## Quick start

```bash
# 1. Fork and clone
git clone https://github.com/<your-username>/claude-skills
cd claude-skills

# 2. Create your skill folder
mkdir -p skills/<your-skill-name>

# 3. Write the skill
cp skills/spring-boot-4-pro/SKILL.md skills/<your-skill-name>/SKILL.md
# Edit it to fit your domain

# 4. Update the README table
# Add a row to the "Available Skills" table in README.md

# 5. Open a PR
git add .
git commit -m "feat: add <your-skill-name> skill"
git push origin main
```

## Skill file format

```markdown
---
name: your-skill-name
description: |
  One paragraph describing when Claude should activate this skill.
  Be specific about technologies, versions, and trigger phrases.
  Include action words: "Use when...", "Trigger for...", "Activate on..."
---

## Section 1 — Reference tables
Version matrices, dependency maps, etc.

## Section 2 — Core concepts
Key patterns, APIs, configuration.

## Section 3 — Code examples
Before/after, common patterns, gotchas.

## Section 4 — Resources
Links to official docs.
```

## Quality checklist

Before submitting a PR, verify:

- [ ] `name` in frontmatter matches the folder name exactly
- [ ] `description` is specific enough to auto-trigger correctly
- [ ] Version numbers are sourced from official release notes (include links)
- [ ] Code examples compile / are syntactically correct
- [ ] Before/after examples exist for any breaking changes
- [ ] README table updated with the new skill
- [ ] Skill tested in Claude.ai and behaves as expected

## Updating an existing skill

If a new version of a framework is released:

1. Update version numbers in the dependency table
2. Add a "New in vX.Y" section for noteworthy changes
3. Move outdated patterns to a "Legacy / Migration" section
4. Update the PR description with what changed and the source

## PR title convention

```
feat: add <skill-name> skill
fix: update <skill-name> to Framework vX.Y
docs: improve <skill-name> code examples
```

## Questions?

Open an issue and tag it with `question`. We're happy to help you shape a skill before you write the full version.
