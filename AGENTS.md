## Upstream synchronization

- `master` mirrors `Suwayomi/Suwayomi-Server`; keep fork-specific changes on `release/orangepi`.
- When bringing upstream changes into `release/orangepi`, do not overwrite the fork's Node.js LTS setup with an upstream Node version:
    - keep the fork's Node.js LTS version in `.nvmrc`;
    - keep the Orange Pi release workflow reading the Node version from `.nvmrc`.
- Resolve conflicts in these Node.js settings in favor of `release/orangepi`, while accepting unrelated upstream changes. Changing the Node.js LTS line is a deliberate maintenance change, separate from an upstream sync, and must update `.nvmrc` and the workflow together.
- Before publishing an upstream sync, verify that `.nvmrc`, the Orange Pi release workflow and the Node version used by the full-image WebView test agree.
