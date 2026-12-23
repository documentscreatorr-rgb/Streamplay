(function () {
  if (window.__spAdBlockInjected) return;
  window.__spAdBlockInjected = true;

  window.__spAdBlockConfig = window.__spAdBlockConfig || {
    enabled: true,
    cosmetic: true
  };

  window.__spSetAdBlockConfig = function (enabled, cosmetic) {
    window.__spAdBlockConfig.enabled = !!enabled;
    window.__spAdBlockConfig.cosmetic = !!cosmetic;
    if (cosmetic && enabled) {
      sweepCosmeticAds();
    }
  };

  const AD_SELECTORS = [
    'ytm-promoted-sparkles-web-renderer',
    'ytm-promoted-sparkles-text-search-renderer',
    'ytm-ad-slot-renderer',
    'ad-slot-renderer',
    'ytm-companion-slot-renderer',
    'ytm-statement-banner-renderer',
    'ytm-banner-promo-renderer',
    'ytm-primetime-promo-renderer',
    'ytm-mealbar-promo-renderer',
    'ytm-search-pyv-renderer',
    'ytm-in-feed-ad-layout-renderer',
    'ytm-carousel-ad-renderer',
    'ytm-brand-video-shelf-renderer',
    'ytm-brand-video-singleton-renderer',
    '[data-ad-slot]',
    '.ytd-display-ad-renderer',
    '.ytp-ad-overlay-container',
    '.ytp-ad-image-overlay',
    '.ytp-ad-text-overlay',
    '.ytp-paid-content-overlay',
    '.ad-interrupting .ytp-ad-player-overlay',
    '.ytp-ad-action-interstitial'
  ];

  let wasMutedBeforeAd = null;
  let savedVolumeBeforeAd = null;
  let adSweepScheduled = false;

  function stripAdFields(obj) {
    if (!obj || typeof obj !== 'object') return obj;
    const keysToDelete = [
      'adPlacements',
      'playerAds',
      'adSlots',
      'adBreakHeartbeatParams',
      'adParams',
      'ad3Module'
    ];
    for (const k of keysToDelete) {
      if (k in obj) delete obj[k];
    }
    return obj;
  }

  // Intercept player JSON responses to remove ad placements before playback
  if (typeof window.fetch === 'function' && !window.__spFetchPatched) {
    window.__spFetchPatched = true;
    const originalFetch = window.fetch;
    window.fetch = async function (...args) {
      const response = await originalFetch.apply(this, args);
      try {
        if (!window.__spAdBlockConfig.enabled) return response;
        const reqUrl = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
        if (
          reqUrl.includes('/youtubei/v1/player') ||
          reqUrl.includes('/youtubei/v1/next') ||
          reqUrl.includes('/youtubei/v1/browse')
        ) {
          const clone = response.clone();
          const contentType = clone.headers.get('content-type') || '';
          if (contentType.includes('application/json')) {
            const json = await clone.json();
            stripAdFields(json);
            const headers = new Headers(response.headers);
            return new Response(JSON.stringify(json), {
              status: response.status,
              statusText: response.statusText,
              headers: headers
            });
          }
        }
      } catch (_) {}
      return response;
    };
  }

  function sweepCosmeticAds() {
    if (!window.__spAdBlockConfig.enabled || !window.__spAdBlockConfig.cosmetic) return;

    for (const selector of AD_SELECTORS) {
      const nodes = document.querySelectorAll(selector);
      for (const node of nodes) {
        if (node.style.display !== 'none') {
          node.style.setProperty('display', 'none', 'important');
          node.setAttribute('data-sp-ad-hidden', '1');
        }
      }
    }

    // Collapse YouTube Premium / Open App promo dialogs without breaking normal menus
    const dialogs = document.querySelectorAll('tp-yt-paper-dialog, ytm-mealbar-promo-renderer');
    for (const dlg of dialogs) {
      const text = (dlg.textContent || '').toLowerCase();
      if (
        text.includes('youtube premium') ||
        text.includes('try it free') ||
        text.includes('get youtube') ||
        text.includes('ad-free')
      ) {
        dlg.style.setProperty('display', 'none', 'important');
        const backdrop = document.querySelector('tp-yt-iron-overlay-backdrop');
        if (backdrop) backdrop.style.setProperty('display', 'none', 'important');
      }
    }
  }

  function handleVideoAds() {
    if (!window.__spAdBlockConfig.enabled) return;

    const player = document.querySelector('#movie_player, .html5-video-player');
    const video = document.querySelector('video');
    if (!player || !video) return;

    const isAdShowing =
      player.classList.contains('ad-showing') ||
      player.classList.contains('ad-interrupting');

    if (isAdShowing) {
      if (wasMutedBeforeAd === null) {
        wasMutedBeforeAd = video.muted;
        savedVolumeBeforeAd = video.volume;
      }
      video.muted = true;

      const skipSelectors = [
        '.ytp-ad-skip-button',
        '.ytp-ad-skip-button-modern',
        '.ytp-skip-ad-button',
        'button[aria-label*="Skip" i]',
        '.ytp-ad-overlay-close-button'
      ];
      for (const sel of skipSelectors) {
        const btn = document.querySelector(sel);
        if (btn && typeof btn.click === 'function') {
          btn.click();
        }
      }

      if (isFinite(video.duration) && video.duration > 0.5 && video.currentTime < video.duration - 0.15) {
        try {
          video.currentTime = video.duration - 0.05;
        } catch (_) {}
      }
    } else if (wasMutedBeforeAd !== null) {
      video.muted = wasMutedBeforeAd;
      if (savedVolumeBeforeAd !== null) {
        video.volume = savedVolumeBeforeAd;
      }
      wasMutedBeforeAd = null;
      savedVolumeBeforeAd = null;
    }
  }

  function scheduleSweep() {
    if (adSweepScheduled) return;
    adSweepScheduled = true;
    requestAnimationFrame(function () {
      adSweepScheduled = false;
      sweepCosmeticAds();
      handleVideoAds();
    });
  }

  const observer = new MutationObserver(scheduleSweep);
  const target = document.documentElement || document.body;
  if (target) {
    observer.observe(target, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ['class']
    });
  }

  setInterval(function () {
    sweepCosmeticAds();
    handleVideoAds();
  }, 600);

  sweepCosmeticAds();
  handleVideoAds();
})();
