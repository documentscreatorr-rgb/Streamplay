(function () {
  if (window.__spPlayerEnhancerInjected) return;
  window.__spPlayerEnhancerInjected = true;

  window.__spZoomState = {
    mode: 'fit', // 'fit' | 'fill' | 'custom'
    scale: 1.0,
    maxScale: 3.0,
    panX: 0,
    panY: 0
  };

  window.__spVolumeBoostPercent = 100;
  const audioNodeMap = new WeakMap();
  let sharedAudioCtx = null;

  function getActiveVideo() {
    return document.querySelector('#movie_player video') || document.querySelector('video');
  }

  function ensureAudioPipeline(video) {
    if (!video) return null;
    let entry = audioNodeMap.get(video);
    if (entry) return entry;

    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return null;
      if (!sharedAudioCtx) {
        sharedAudioCtx = new AudioCtx();
      }
      if (sharedAudioCtx.state === 'suspended') {
        sharedAudioCtx.resume().catch(function () {});
      }
      const source = sharedAudioCtx.createMediaElementSource(video);
      const compressor = sharedAudioCtx.createDynamicsCompressor();
      compressor.threshold.setValueAtTime(-12, sharedAudioCtx.currentTime);
      compressor.knee.setValueAtTime(24, sharedAudioCtx.currentTime);
      compressor.ratio.setValueAtTime(6, sharedAudioCtx.currentTime);
      compressor.attack.setValueAtTime(0.005, sharedAudioCtx.currentTime);
      compressor.release.setValueAtTime(0.15, sharedAudioCtx.currentTime);

      const gainNode = sharedAudioCtx.createGain();
      source.connect(compressor);
      compressor.connect(gainNode);
      gainNode.connect(sharedAudioCtx.destination);

      entry = { source: source, compressor: compressor, gainNode: gainNode };
      audioNodeMap.set(video, entry);
      return entry;
    } catch (_) {
      return null;
    }
  }

  window.__spSetVolumeBoost = function (percent) {
    const clamped = Math.max(0, Math.min(200, Number(percent) || 0));
    window.__spVolumeBoostPercent = clamped;

    const video = getActiveVideo();
    if (!video) return clamped;

    if (clamped <= 100) {
      video.volume = clamped / 100.0;
      const entry = audioNodeMap.get(video);
      if (entry && sharedAudioCtx) {
        entry.gainNode.gain.setTargetAtTime(1.0, sharedAudioCtx.currentTime, 0.02);
      }
    } else {
      video.volume = 1.0;
      const entry = ensureAudioPipeline(video);
      if (entry && sharedAudioCtx) {
        if (sharedAudioCtx.state === 'suspended') {
          sharedAudioCtx.resume().catch(function () {});
        }
        const boostGain = clamped / 100.0; // 1.0 to 2.0
        entry.gainNode.gain.setTargetAtTime(boostGain, sharedAudioCtx.currentTime, 0.02);
      }
    }
    return clamped;
  };

  window.__spComputeFillScale = function () {
    const video = getActiveVideo();
    if (!video || !video.videoWidth || !video.videoHeight) return 1.25;
    const container = video.closest('#movie_player, .html5-video-player') || video.parentElement;
    if (!container) return 1.25;
    const rect = container.getBoundingClientRect();
    if (!rect.width || !rect.height) return 1.25;

    const containerRatio = rect.width / rect.height;
    const videoRatio = video.videoWidth / video.videoHeight;
    let fillScale = 1.0;
    if (containerRatio > videoRatio) {
      fillScale = containerRatio / videoRatio;
    } else {
      fillScale = videoRatio / containerRatio;
    }
    return Math.max(1.0, Math.min(window.__spZoomState.maxScale, Number(fillScale.toFixed(2))));
  };

  function applyVideoTransform() {
    const video = getActiveVideo();
    if (!video) return;

    const st = window.__spZoomState;
    video.style.setProperty('will-change', 'transform', 'important');
    video.style.setProperty('transform-origin', 'center center', 'important');
    video.style.setProperty('transition', 'transform 0.08s ease-out', 'important');

    if (st.mode === 'fit' || st.scale <= 1.01) {
      video.style.setProperty('object-fit', 'contain', 'important');
      video.style.setProperty('transform', 'translate(0px, 0px) scale(1)', 'important');
    } else {
      video.style.setProperty('object-fit', 'contain', 'important');
      video.style.setProperty(
        'transform',
        'translate(' + st.panX.toFixed(1) + 'px, ' + st.panY.toFixed(1) + 'px) scale(' + st.scale.toFixed(3) + ')',
        'important'
      );
    }
  }

  window.__spSetMaxZoom = function (maxScale) {
    window.__spZoomState.maxScale = Math.max(1.0, Math.min(3.0, Number(maxScale) || 3.0));
  };

  window.__spSetZoomMode = function (mode) {
    const st = window.__spZoomState;
    st.mode = mode;
    st.panX = 0;
    st.panY = 0;
    if (mode === 'fit') {
      st.scale = 1.0;
    } else if (mode === 'fill') {
      st.scale = window.__spComputeFillScale();
    }
    applyVideoTransform();
    return Math.round(st.scale * 100);
  };

  window.__spSetZoomScale = function (scale, panX, panY) {
    const st = window.__spZoomState;
    const clamped = Math.max(1.0, Math.min(st.maxScale, Number(scale) || 1.0));
    st.scale = clamped;
    st.mode = clamped <= 1.01 ? 'fit' : 'custom';
    if (typeof panX === 'number') st.panX = panX;
    if (typeof panY === 'number') st.panY = panY;
    if (st.scale <= 1.01) {
      st.panX = 0;
      st.panY = 0;
    }
    applyVideoTransform();
    return Math.round(st.scale * 100);
  };

  window.__spSetPipMode = function (enabled) {
    if (enabled) {
      document.documentElement.classList.add('sp-pip-mode');
    } else {
      document.documentElement.classList.remove('sp-pip-mode');
    }
    applyVideoTransform();
  };

  window.__spPlayerControl = function (action, value) {
    const video = getActiveVideo();
    if (!video) return false;
    switch (action) {
      case 'play':
        video.play().catch(function () {});
        return true;
      case 'pause':
        video.pause();
        return true;
      case 'toggle':
        if (video.paused) video.play().catch(function () {});
        else video.pause();
        return true;
      case 'seekBack10':
        video.currentTime = Math.max(0, (video.currentTime || 0) - 10);
        return true;
      case 'seekForward10':
        video.currentTime = Math.min(video.duration || (video.currentTime + 10), (video.currentTime || 0) + 10);
        return true;
      case 'setSpeed':
        video.playbackRate = Math.max(0.25, Math.min(2.5, Number(value) || 1.0));
        return true;
      default:
        return false;
    }
  };

  window.__spGetVideoDetails = function () {
    const url = location.href;
    const isWatchPage = url.includes('/watch');
    const isShorts = url.includes('/shorts/');
    const video = getActiveVideo();

    let videoId = '';
    try {
      const parsed = new URL(url);
      videoId = parsed.searchParams.get('v') || '';
      if (!videoId && isShorts) {
        const parts = parsed.pathname.split('/shorts/');
        if (parts[1]) videoId = parts[1].split('/')[0];
      }
    } catch (_) {}

    const titleEl =
      document.querySelector('h2.slim-video-information-title .yt-core-attributed-string') ||
      document.querySelector('.slim-video-information-title') ||
      document.querySelector('h1.title') ||
      document.querySelector('meta[name="title"]');

    const channelEl =
      document.querySelector('.slim-owner-icon-and-title .yt-core-attributed-string') ||
      document.querySelector('ytm-slim-owner-renderer .owner-name') ||
      document.querySelector('a.slim-owner-channel-name');

    const title =
      (titleEl && (titleEl.textContent || titleEl.getAttribute('content'))) ||
      document.title.replace(/\s*-\s*YouTube$/i, '') ||
      'YouTube Video';

    const channel = (channelEl && channelEl.textContent && channelEl.textContent.trim()) || 'YouTube Channel';

    const dlBtn = document.querySelector(
      'ytm-download-button-renderer button, button[aria-label*="Download" i], ytm-button-renderer[icon="DOWNLOAD"] button'
    );

    const src = (video && (video.currentSrc || video.src)) || '';
    const isDirectNonBlob = src.startsWith('http://') || src.startsWith('https://');

    return {
      url: url,
      isWatchPage: isWatchPage,
      isShorts: isShorts,
      isPlaying: !!(video && !video.paused && !video.ended && video.readyState > 1),
      videoId: videoId,
      title: title.trim(),
      channel: channel,
      currentTime: video ? Math.floor(video.currentTime || 0) : 0,
      duration: video && isFinite(video.duration) ? Math.floor(video.duration) : 0,
      hasNativeDownload: !!dlBtn,
      directStreamUrl: isDirectNonBlob ? src : '',
      thumbnailUrl: videoId ? 'https://i.ytimg.com/vi/' + videoId + '/hqdefault.jpg' : ''
    };
  };

  window.__spTriggerNativeDownload = function () {
    const dlBtn = document.querySelector(
      'ytm-download-button-renderer button, button[aria-label*="Download" i], ytm-button-renderer[icon="DOWNLOAD"] button'
    );
    if (dlBtn && typeof dlBtn.click === 'function') {
      dlBtn.click();
      return true;
    }
    return false;
  };

  window.__spClearSearchHistory = function () {
    try {
      const searchKeyRegex = /search|query|history|yt\.innertube::search|yt-remote/i;
      for (let i = localStorage.length - 1; i >= 0; i--) {
        const key = localStorage.key(i);
        if (key && searchKeyRegex.test(key)) {
          localStorage.removeItem(key);
        }
      }
      for (let i = sessionStorage.length - 1; i >= 0; i--) {
        const key = sessionStorage.key(i);
        if (key && searchKeyRegex.test(key)) {
          sessionStorage.removeItem(key);
        }
      }
      if (window.indexedDB && typeof window.indexedDB.databases === 'function') {
        window.indexedDB.databases().then(function (dbs) {
          dbs.forEach(function (db) {
            if (db.name && /search|yt|history/i.test(db.name)) {
              window.indexedDB.deleteDatabase(db.name);
            }
          });
        }).catch(function () {});
      }
    } catch (_) {}
  };

  let lastStateSignature = '';
  function notifyNativeState() {
    if (!window.StreamPlayBridge || typeof window.StreamPlayBridge.onPlayerStateChanged !== 'function') {
      return;
    }
    try {
      const info = window.__spGetVideoDetails();
      const sig = [
        info.url,
        info.isWatchPage,
        info.isPlaying,
        info.videoId,
        info.title,
        info.channel
      ].join('|');
      if (sig !== lastStateSignature) {
        lastStateSignature = sig;
        window.StreamPlayBridge.onPlayerStateChanged(JSON.stringify(info));
      }
    } catch (_) {}
  }

  // Re-apply boost & zoom smoothly when YouTube swaps <video> elements in SPA navigation
  const videoObserver = new MutationObserver(function () {
    const video = getActiveVideo();
    if (video && !video.__spHooked) {
      video.__spHooked = true;
      video.addEventListener('play', function () {
        if (window.__spVolumeBoostPercent !== 100) {
          window.__spSetVolumeBoost(window.__spVolumeBoostPercent);
        }
        applyVideoTransform();
        notifyNativeState();
      });
      video.addEventListener('pause', notifyNativeState);
      video.addEventListener('ended', notifyNativeState);
      video.addEventListener('loadedmetadata', function () {
        if (window.__spZoomState.mode === 'fill') {
          window.__spZoomState.scale = window.__spComputeFillScale();
        }
        applyVideoTransform();
        notifyNativeState();
      });
    }
  });

  if (document.documentElement) {
    videoObserver.observe(document.documentElement, { childList: true, subtree: true });
  }

  setInterval(notifyNativeState, 1200);
})();
