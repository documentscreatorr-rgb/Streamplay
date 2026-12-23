(function () {
  if (window.__spHideShortsInjected) return;
  window.__spHideShortsInjected = true;

  window.__spHideShorts = false;

  function convertShortsUrl(url) {
    if (!url || !window.__spHideShorts) return null;
    const match = url.match(/https?:\/\/[^/]+\/shorts\/([A-Za-z0-9_-]{6,})/);
    if (match && match[1]) {
      return 'https://m.youtube.com/watch?v=' + match[1];
    }
    if (url.startsWith('/shorts/')) {
      const id = url.replace('/shorts/', '').split(/[?#&/]/)[0];
      if (id) return 'https://m.youtube.com/watch?v=' + id;
    }
    return null;
  }

  function redirectIfOnShorts() {
    if (!window.__spHideShorts) return;
    const redirected = convertShortsUrl(location.href);
    if (redirected && redirected !== location.href) {
      location.replace(redirected);
    }
  }

  function applyShortsVisibility() {
    const root = document.documentElement;
    if (!root) return;
    if (window.__spHideShorts) {
      root.classList.add('sp-hide-shorts');
    } else {
      root.classList.remove('sp-hide-shorts');
      return;
    }

    const selectors = [
      'ytm-reel-shelf-renderer',
      'ytm-shorts-lockup-view-model',
      'ytm-rich-section-renderer',
      'ytm-pivot-bar-item-renderer .pivot-shorts'
    ];

    for (const sel of selectors) {
      const els = document.querySelectorAll(sel);
      for (const el of els) {
        if (sel === 'ytm-rich-section-renderer') {
          if (el.querySelector('ytm-shorts-lockup-view-model, ytm-reel-shelf-renderer, a[href*="/shorts/"]')) {
            el.style.setProperty('display', 'none', 'important');
          }
        } else {
          const target = el.closest('ytm-pivot-bar-item-renderer') || el;
          target.style.setProperty('display', 'none', 'important');
        }
      }
    }

    // Hide individual feed video cards pointing to /shorts/
    const shortLinks = document.querySelectorAll('a[href*="/shorts/"]');
    for (const link of shortLinks) {
      const card = link.closest('ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-rich-item-renderer');
      if (card) {
        card.style.setProperty('display', 'none', 'important');
      }
    }

    // Hide "Shorts" filter chips
    const chips = document.querySelectorAll('ytm-chip-cloud-chip-renderer');
    for (const chip of chips) {
      if ((chip.textContent || '').trim().toLowerCase() === 'shorts') {
        chip.style.setProperty('display', 'none', 'important');
      }
    }
  }

  window.__spSetHideShorts = function (enabled) {
    window.__spHideShorts = !!enabled;
    if (window.__spHideShorts) {
      redirectIfOnShorts();
    }
    applyShortsVisibility();
  };

  if (!window.__spShortsNavPatched) {
    window.__spShortsNavPatched = true;
    const origPush = history.pushState;
    const origReplace = history.replaceState;
    history.pushState = function () {
      const res = origPush.apply(this, arguments);
      setTimeout(redirectIfOnShorts, 0);
      setTimeout(applyShortsVisibility, 50);
      return res;
    };
    history.replaceState = function () {
      const res = origReplace.apply(this, arguments);
      setTimeout(redirectIfOnShorts, 0);
      setTimeout(applyShortsVisibility, 50);
      return res;
    };
    window.addEventListener('popstate', function () {
      redirectIfOnShorts();
      applyShortsVisibility();
    });
    document.addEventListener('click', function (e) {
      if (!window.__spHideShorts) return;
      const anchor = e.target && e.target.closest ? e.target.closest('a[href*="/shorts/"]') : null;
      if (anchor) {
        const converted = convertShortsUrl(anchor.getAttribute('href') || '');
        if (converted) {
          e.preventDefault();
          e.stopPropagation();
          location.href = converted;
        }
      }
    }, true);
  }

  const observer = new MutationObserver(function () {
    if (window.__spHideShorts) {
      applyShortsVisibility();
    }
  });
  if (document.documentElement) {
    observer.observe(document.documentElement, { childList: true, subtree: true });
  }
})();
