# Design language

**Read this before any UI work** in Enhanced Glance: settings pages, sheets, dialogs, cards or mocks.

Enhanced Glance shares one design language with Origami and Enhanced Feed. The canonical copy lives
in origami-core and is not copied here:

**[origami-core › DESIGN.md](https://github.com/dawnofwar911/origami-core/blob/main/DESIGN.md)**

- Start with its section 8 ("Before you build UI") checklist.
- When the code and that document differ, fix the code or update the document (a PR to
  origami-core) in the same change. Don't let them drift.
- A new component or rule goes into that document in the same PR, or in an origami-core PR that the
  Enhanced Glance PR links.
- It is documentation, not wire contract: changing it needs no core tag or submodule bump.

Enhanced Glance's own settings structure and motion are in [SETTINGS.md](SETTINGS.md).
