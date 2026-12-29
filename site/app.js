(function initBrumClassicsSite(root) {
  'use strict';

  const REPOSITORY = 'GBrum0o0/BRUMCLASSICS';
  const RELEASES_PAGE_URL = 'https://github.com/GBrum0o0/BRUMCLASSICS/releases';
  const LATEST_RELEASE_PAGE_URL = 'https://github.com/GBrum0o0/BRUMCLASSICS/releases/latest';
  const GITHUB_LATEST_API_URL = 'https://api.github.com/repos/GBrum0o0/BRUMCLASSICS/releases/latest';
  const MANIFEST_RELATIVE_URL = './brumclassics-releases-manifest.json';

  const SEMVER_RE = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/;
  const SHA256_HEX_RE = /^[a-f0-9]{64}$/;
  const SHA256_DIGEST_RE = /^sha256:([a-f0-9]{64})$/i;
  const MAX_BINARY_BYTES = 2 ** 31 - 1;

  function parseStrictSemver(value) {
    if (typeof value !== 'string') return null;
    const trimmed = value.trim();
    if (!SEMVER_RE.test(trimmed)) return null;
    return trimmed;
  }

  function parseSha256Hex(value) {
    if (typeof value !== 'string') return null;
    const normalized = value.trim().toLowerCase();
    return SHA256_HEX_RE.test(normalized) ? normalized : null;
  }

  function parseAssetDigest(value) {
    if (typeof value !== 'string') return null;
    const match = SHA256_DIGEST_RE.exec(value.trim());
    return match ? match[1].toLowerCase() : null;
  }

  function parseValidSize(value) {
    if (!Number.isSafeInteger(value) || value <= 0 || value > MAX_BINARY_BYTES) return null;
    return value;
  }

  function isAllowedHttpsUrl(rawUrl, options = {}) {
    if (typeof rawUrl !== 'string' || !rawUrl.trim() || rawUrl.length > 2048) return null;
    let parsed;
    try {
      parsed = new URL(rawUrl);
    } catch {
      return null;
    }
    if (parsed.protocol !== 'https:') return null;
    if (parsed.username || parsed.password) return null;
    if (parsed.port && parsed.port !== '443') return null;
    if (parsed.hash) return null;

    const host = parsed.hostname.toLowerCase();
    const pathname = parsed.pathname;

    if (host === 'github.com') {
      if (pathname === `/${REPOSITORY}` || pathname.startsWith(`/${REPOSITORY}/`)) {
        return parsed.href;
      }
      return null;
    }
    if (host === 'api.github.com') {
      if (pathname === `/repos/${REPOSITORY}` || pathname.startsWith(`/repos/${REPOSITORY}/`)) {
        return parsed.href;
      }
      return null;
    }
    if (host === 'raw.githubusercontent.com') {
      if (pathname.startsWith(`/${REPOSITORY}/`)) {
        return parsed.href;
      }
      return null;
    }
    if (options.allowRedirectHosts && (host === 'objects.githubusercontent.com' || host === 'release-assets.githubusercontent.com')) {
      return parsed.href;
    }
    return null;
  }

  function formatBytes(bytes) {
    const valid = parseValidSize(bytes);
    if (!valid) return 'Indisponível';
    const mb = valid / (1024 * 1024);
    if (mb >= 1024) {
      return `${(mb / 1024).toFixed(2).replace('.', ',')} GB (${valid.toLocaleString('pt-BR')} bytes)`;
    }
    return `${mb.toFixed(1).replace('.', ',')} MB (${valid.toLocaleString('pt-BR')} bytes)`;
  }

  function parseManifestDistribution(manifest) {
    if (!manifest || typeof manifest !== 'object' || Array.isArray(manifest)) return null;
    if (manifest.schema !== 1 || manifest.product !== 'brumclassics' || manifest.repository !== REPOSITORY) return null;
    const channels = manifest.channels;
    if (!channels || typeof channels !== 'object') return null;

    const portable = channels.desktopPortable;
    if (!portable || typeof portable !== 'object') return null;
    const version = parseStrictSemver(portable.version);
    if (!version || portable.tag !== `v${version}`) return null;

    const artifact = portable.artifact;
    if (!artifact || typeof artifact !== 'object') return null;
    const size = parseValidSize(artifact.size);
    const sha256 = parseSha256Hex(artifact.sha256);
    const portableUrl = isAllowedHttpsUrl(artifact.downloadUrl);
    const releaseUrl = isAllowedHttpsUrl(portable.releaseUrl);
    if (!size || !sha256 || !portableUrl || !releaseUrl) return null;

    let installer = null;
    if (portable.installer && typeof portable.installer === 'object') {
      const instName = typeof portable.installer.name === 'string' ? portable.installer.name.trim() : '';
      const instSize = parseValidSize(portable.installer.size);
      const instSha = parseSha256Hex(portable.installer.sha256);
      const instUrl = isAllowedHttpsUrl(portable.installer.downloadUrl);
      if (instName && instSize && instSha && instUrl) {
        installer = {
          name: instName,
          size: instSize,
          sha256: instSha,
          downloadUrl: instUrl
        };
      }
    }

    let modular = null;
    if (channels.desktopModular && typeof channels.desktopModular === 'object') {
      const modVersion = parseStrictSemver(channels.desktopModular.version);
      const fullBytes = parseValidSize(channels.desktopModular.modalities?.full?.downloadBytes);
      const modReleaseUrl = isAllowedHttpsUrl(channels.desktopModular.releaseUrl);
      const modManifestUrl = isAllowedHttpsUrl(channels.desktopModular.manifestAsset?.downloadUrl);
      if (modVersion === version && fullBytes && modReleaseUrl && modManifestUrl) {
        modular = {
          version: modVersion,
          downloadBytes: fullBytes,
          releaseUrl: modReleaseUrl,
          manifestUrl: modManifestUrl
        };
      }
    }

    const android = parseMobileChannel(channels.android, 'android-v');
    const ios = parseMobileChannel(channels.ios, 'ios-v');
    const sidestoreUrl = isAllowedHttpsUrl(channels.sidestore?.sourceUrl);

    return {
      source: 'manifest',
      version,
      tag: portable.tag,
      channelLabel: 'Estável / Oficial',
      publishedAt: typeof portable.publishedAt === 'string' ? portable.publishedAt : null,
      releaseUrl,
      portable: {
        name: typeof artifact.name === 'string' ? artifact.name : 'BRUMCLASSICS-OFICIAL.exe',
        size,
        sha256,
        downloadUrl: portableUrl
      },
      installer,
      modular,
      mobile: { android, ios, sidestoreUrl }
    };
  }

  function parseMobileChannel(entry, tagPrefix) {
    if (!entry || typeof entry !== 'object') return null;
    const version = parseStrictSemver(entry.version);
    if (!version || entry.tag !== `${tagPrefix}${version}`) return null;
    const releaseUrl = isAllowedHttpsUrl(entry.releaseUrl);
    const downloadUrl = isAllowedHttpsUrl(entry.artifact?.downloadUrl);
    const size = parseValidSize(entry.artifact?.size);
    const sha256 = parseSha256Hex(entry.artifact?.sha256);
    if (!releaseUrl || !downloadUrl || !size || !sha256) return null;
    return { version, tag: entry.tag, releaseUrl, downloadUrl, size, sha256 };
  }

  function parseGitHubLatestRelease(release) {
    if (!release || typeof release !== 'object' || Array.isArray(release)) return null;
    if (release.draft !== false || release.prerelease !== false) return null;
    if (typeof release.tag_name !== 'string' || !release.tag_name.startsWith('v')) return null;

    const version = parseStrictSemver(release.tag_name.slice(1));
    if (!version) return null;

    const releaseUrl = isAllowedHttpsUrl(release.html_url) ||
      isAllowedHttpsUrl(`${RELEASES_PAGE_URL}/tag/${encodeURIComponent(release.tag_name)}`);
    if (!releaseUrl) return null;

    const assets = Array.isArray(release.assets) ? release.assets : [];
    const exeAsset = assets.find((item) =>
      item &&
      item.name === 'BRUMCLASSICS-OFICIAL.exe' &&
      (item.state === undefined || item.state === 'uploaded')
    );
    if (!exeAsset) return null;

    const size = parseValidSize(exeAsset.size);
    const downloadUrl = isAllowedHttpsUrl(exeAsset.browser_download_url, { allowRedirectHosts: true });
    if (!size || !downloadUrl) return null;

    const sha256 = parseAssetDigest(exeAsset.digest);

    const installerAsset = assets.find((item) =>
      item &&
      (item.name === 'Brum-Classics-Installer.exe' || item.name === 'Brum Classics Installer.exe') &&
      (item.state === undefined || item.state === 'uploaded')
    );
    const installerDownloadUrl = installerAsset
      ? isAllowedHttpsUrl(installerAsset.browser_download_url, { allowRedirectHosts: true })
      : null;
    const installerSize = installerAsset ? parseValidSize(installerAsset.size) : null;

    return {
      source: 'github-api',
      version,
      tag: release.tag_name,
      channelLabel: 'Estável / Oficial',
      publishedAt: typeof release.published_at === 'string' ? release.published_at : null,
      releaseUrl,
      portable: {
        name: exeAsset.name,
        size,
        sha256,
        downloadUrl
      },
      installer: installerDownloadUrl && installerSize
        ? { name: installerAsset.name, size: installerSize, downloadUrl: installerDownloadUrl }
        : null,
      modular: null,
      mobile: null
    };
  }

  function applyStatusToDom(doc, state) {
    if (!doc) return;
    const setText = (id, text) => {
      const el = doc.getElementById(id);
      if (el) el.textContent = text;
    };
    const setHref = (id, url) => {
      const el = doc.getElementById(id);
      const safe = isAllowedHttpsUrl(url, { allowRedirectHosts: true });
      if (el && safe) el.setAttribute('href', safe);
    };

    const badge = doc.getElementById('status-badge');
    if (!state) {
      if (badge) {
        badge.textContent = 'Canal oficial GitHub';
        badge.setAttribute('data-state', 'fallback');
      }
      setText('release-version', 'Consulte GitHub Releases');
      setText('release-channel', 'Estável / Oficial');
      setText('release-size', 'Ver página da release oficial');
      setText('release-sha256', 'Disponível em SHA256SUMS.txt na release oficial');
      setText('status-note', 'Não foi possível consultar o manifesto local ou a API pública agora. Os links diretos para o repositório oficial continuam disponíveis.');
      setHref('cta-installer', LATEST_RELEASE_PAGE_URL);
      setHref('cta-portable', LATEST_RELEASE_PAGE_URL);
      setHref('cta-releases', RELEASES_PAGE_URL);
      return;
    }

    if (badge) {
      badge.textContent = state.source === 'manifest' ? 'Manifesto oficial verificado' : 'Release oficial GitHub';
      badge.setAttribute('data-state', 'verified');
    }
    const statusPanel = typeof doc.querySelector === 'function' ? doc.querySelector('.status-panel') : null;
    if (statusPanel) {
      statusPanel.setAttribute('data-resolved', 'true');
    }

    setText('release-version', `${state.version} (${state.tag})`);
    setText('release-channel', state.channelLabel);
    setText('release-size', formatBytes(state.portable.size));
    setText(
      'release-sha256',
      state.portable.sha256 || 'Publicado em SHA256SUMS.txt / BRUMCLASSICS-DESKTOP-PROVENANCE.json'
    );
    setHref('cta-portable', state.portable.downloadUrl);
    setHref('cta-releases', state.releaseUrl);

    if (state.installer) {
      setHref('cta-installer', state.installer.downloadUrl);
      setText('installer-meta', `Instalador Windows x64 (${formatBytes(state.installer.size)})`);
      setText('status-note', `Release oficial ${state.tag} validada sem prereleases.`);
    } else if (state.modular) {
      setHref('cta-installer', state.modular.releaseUrl);
      setText('installer-meta', `Catálogo modular ${state.tag} · completo ${formatBytes(state.modular.downloadBytes)}`);
      setText('status-note', `Manifesto oficial e catálogo modular ${state.tag} verificados.`);
    } else {
      setHref('cta-installer', state.releaseUrl);
      setText('installer-meta', `Canal oficial ${state.tag} no GitHub Releases (modular em implantação)`);
      setText('status-note', `Release oficial ${state.tag} verificada via ${state.source === 'manifest' ? 'manifesto público' : 'GitHub Releases'}.`);
    }

    if (state.mobile) {
      const mobileEl = doc.getElementById('mobile-release-status');
      const android = state.mobile.android;
      const ios = state.mobile.ios;
      const sidestoreUrl = isAllowedHttpsUrl(state.mobile.sidestoreUrl);
      if (mobileEl && (android || ios || sidestoreUrl)) {
        if (typeof doc.createElement === 'function' && typeof mobileEl.replaceChildren === 'function') {
          const nodes = [doc.createTextNode('Versões oficiais no manifesto: ')];
          const appendLink = (label, rawUrl) => {
            const safe = isAllowedHttpsUrl(rawUrl, { allowRedirectHosts: true });
            if (!safe) return;
            if (nodes.length > 1) nodes.push(doc.createTextNode(' · '));
            const link = doc.createElement('a');
            link.setAttribute('href', safe);
            link.setAttribute('target', '_blank');
            link.setAttribute('rel', 'noopener noreferrer');
            link.textContent = label;
            nodes.push(link);
          };
          if (android) appendLink(`APK Android v${android.version}`, android.downloadUrl);
          if (ios) appendLink(`IPA iOS v${ios.version}`, ios.downloadUrl);
          if (sidestoreUrl) appendLink('Fonte SideStore', sidestoreUrl);
          appendLink('Releases', RELEASES_PAGE_URL);
          mobileEl.replaceChildren(...nodes);
        } else {
          const mobileLines = [];
          if (android) mobileLines.push(`Android: v${android.version}`);
          if (ios) mobileLines.push(`iOS: v${ios.version}`);
          if (mobileLines.length > 0) {
            mobileEl.textContent = `Versões oficiais no manifesto: ${mobileLines.join(' · ')}.`;
          }
        }
      }
    }
  }

  async function loadDistributionStatus(fetchImpl, doc) {
    const fetcher = fetchImpl || (typeof fetch === 'function' ? fetch : null);
    if (!fetcher) {
      applyStatusToDom(doc, null);
      return null;
    }

    try {
      const manifestResp = await fetcher(MANIFEST_RELATIVE_URL, {
        headers: { Accept: 'application/json' },
        credentials: 'omit',
        cache: 'no-store'
      });
      if (manifestResp && manifestResp.ok) {
        const manifestJson = await manifestResp.json();
        const parsedManifest = parseManifestDistribution(manifestJson);
        if (parsedManifest) {
          applyStatusToDom(doc, parsedManifest);
          return parsedManifest;
        }
      }
    } catch {
      // Fall back cleanly to official GitHub Releases API
    }

    try {
      const apiResp = await fetcher(GITHUB_LATEST_API_URL, {
        headers: { Accept: 'application/vnd.github+json' },
        credentials: 'omit'
      });
      if (apiResp && apiResp.ok) {
        const releaseJson = await apiResp.json();
        const parsedRelease = parseGitHubLatestRelease(releaseJson);
        if (parsedRelease) {
          applyStatusToDom(doc, parsedRelease);
          return parsedRelease;
        }
      }
    } catch {
      // Fall back cleanly to static GitHub links
    }

    applyStatusToDom(doc, null);
    return null;
  }

  function initScrollReveal(doc) {
    if (!doc || !doc.documentElement) return;
    const targets = doc.querySelectorAll('.section:not(.hero) .card, .section:not(.hero) .shot');
    if (!targets || targets.length === 0) return;

    const reduceMotion = typeof window !== 'undefined'
      && typeof window.matchMedia === 'function'
      && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const ObserverCtor = typeof IntersectionObserver !== 'undefined'
      ? IntersectionObserver
      : (typeof window !== 'undefined' ? window.IntersectionObserver : null);

    if (reduceMotion || typeof ObserverCtor !== 'function') {
      return;
    }

    try {
      const observer = new ObserverCtor((entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add('is-revealed');
            observer.unobserve(entry.target);
          }
        });
      }, { rootMargin: '0px 0px -6% 0px', threshold: 0.05 });

      targets.forEach((el) => {
        el.setAttribute('data-reveal', '1');
        observer.observe(el);
      });
      doc.documentElement.classList.add('has-reveal-motion');

      if (typeof setTimeout === 'function') {
        setTimeout(() => {
          targets.forEach((el) => el.classList.add('is-revealed'));
        }, 1200);
      }
    } catch {
      doc.documentElement.classList.remove('has-reveal-motion');
    }
  }

  const api = {
    REPOSITORY,
    RELEASES_PAGE_URL,
    LATEST_RELEASE_PAGE_URL,
    GITHUB_LATEST_API_URL,
    MANIFEST_RELATIVE_URL,
    parseStrictSemver,
    parseSha256Hex,
    parseAssetDigest,
    parseValidSize,
    isAllowedHttpsUrl,
    formatBytes,
    parseManifestDistribution,
    parseGitHubLatestRelease,
    applyStatusToDom,
    loadDistributionStatus,
    initScrollReveal
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }

  if (typeof document !== 'undefined') {
    const boot = () => {
      initScrollReveal(document);
      loadDistributionStatus(null, document);
    };
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', boot);
    } else {
      boot();
    }
  }
})(typeof globalThis !== 'undefined' ? globalThis : this);
