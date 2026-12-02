/* Version navigation shared by the guides and the Dokka reference. */
(() => {
  const script = document.currentScript;
  if (!script || !script.src) return;
  const root = new URL('../../', script.src);
  fetch(new URL('versions.json', root))
    .then(response => response.ok ? response.json() : Promise.reject())
    .then(versions => {
      if (!Array.isArray(versions) || !versions.length) return;
      const relative = decodeURI(location.pathname.slice(root.pathname.length));
      const current = versions.find(version => version.path && relative.startsWith(version.path)) || versions[0];
      const page = current.path ? relative.slice(current.path.length) : relative;
      const header = document.querySelector('.md-header__inner');
      const api = document.querySelector('#navigation-wrapper .navigation-controls');
      const target = header || api;
      if (!target) return;
      const label = document.createElement('label');
      label.className = 'knapshots-version';
      const select = document.createElement('select');
      select.setAttribute('aria-label', 'Documentation version');
      for (const version of versions) {
        const option = document.createElement('option');
        option.value = version.path;
        option.textContent = version.label;
        option.selected = version.path === current.path;
        select.append(option);
      }
      select.addEventListener('change', async () => {
        const versionRoot = new URL(select.value, root);
        const destination = new URL(page + location.search + location.hash, versionRoot);
        try {
          const response = await fetch(destination, { method: 'HEAD' });
          location.assign(response.ok ? destination.href : versionRoot.href);
        } catch (_) { location.assign(versionRoot.href); }
      });
      label.append(select);
      if (header) {
        const title = header.querySelector('.md-header__title');
        header.insertBefore(label, title ? title.nextSibling : null);
      } else {
        const version = document.querySelector('#library-version');
        if (version) { version.hidden = true; version.after(label); }
        else target.prepend(label);
      }
    }).catch(() => {});
})();
