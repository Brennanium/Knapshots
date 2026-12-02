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
      if (!target || document.querySelector('.knapshots-version')) return;
      const wrapper = document.createElement('div');
      wrapper.className = 'knapshots-version';
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'knapshots-version__current';
      button.setAttribute('aria-label', 'Select documentation version');
      button.setAttribute('aria-expanded', 'false');
      button.textContent = current.label;
      const list = document.createElement('ul');
      list.className = 'knapshots-version__list';
      list.hidden = true;
      for (const version of versions) {
        const item = document.createElement('li');
        const link = document.createElement('a');
        const versionRoot = new URL(version.path, root);
        const destination = new URL(page + location.search + location.hash, versionRoot);
        link.className = 'knapshots-version__link';
        link.href = destination.href;
        link.textContent = version.label;
        if (version.path === current.path) link.setAttribute('aria-current', 'page');
        link.addEventListener('click', async event => {
          if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
          event.preventDefault();
          try {
            const response = await fetch(destination, { method: 'HEAD' });
            location.assign(response.ok ? destination.href : versionRoot.href);
          } catch (_) { location.assign(versionRoot.href); }
        });
        item.append(link);
        list.append(item);
      }
      wrapper.append(button, list);
      if (header) {
        const topic = header.querySelector('.md-header__title .md-header__topic');
        if (topic) topic.append(wrapper);
        else header.insertBefore(wrapper, header.querySelector('.md-header__source'));
      } else {
        const version = document.querySelector('#library-version');
        if (version) { version.hidden = true; version.after(wrapper); }
        else target.prepend(wrapper);
      }
      const setOpen = open => {
        list.hidden = !open;
        button.setAttribute('aria-expanded', String(open));
      };
      button.addEventListener('click', () => setOpen(list.hidden));
      wrapper.addEventListener('keydown', event => {
        if (event.key === 'Escape' && !list.hidden) { setOpen(false); button.focus(); }
      });
      document.addEventListener('click', event => { if (!wrapper.contains(event.target)) setOpen(false); });
      wrapper.addEventListener('focusout', event => { if (!wrapper.contains(event.relatedTarget)) setOpen(false); });
    }).catch(() => {});
})();
