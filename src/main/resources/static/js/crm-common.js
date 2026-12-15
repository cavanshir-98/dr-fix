/* Shared helpers for admin CRM + technician app */
const CRM = (() => {
    const esc = (str) => String(str ?? '')
        .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;').replace(/'/g, '&#39;');

    const money = (v) => v == null ? '—'
        : '$' + Number(v).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

    const dateTime = (v) => {
        if (!v) return '—';
        const d = new Date(v);
        return isNaN(d) ? esc(v) : d.toLocaleString('en-US', { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' });
    };

    const schedule = (date, time) => {
        if (!date) return 'To be scheduled';
        const d = new Date(date + 'T00:00:00');
        const day = isNaN(d) ? date : d.toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric' });
        if (!time) return day;
        const [h, m] = time.split(':').map(Number);
        const t = new Date(2000, 0, 1, h, m).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });
        return `${day}, ${t}`;
    };

    const ago = (v) => {
        if (!v) return 'never';
        const s = Math.round((Date.now() - new Date(v).getTime()) / 1000);
        if (s < 60) return 'just now';
        if (s < 3600) return Math.floor(s / 60) + ' min ago';
        if (s < 86400) return Math.floor(s / 3600) + ' h ago';
        return Math.floor(s / 86400) + ' d ago';
    };

    const isRecent = (v, minutes) => v && (Date.now() - new Date(v).getTime()) < minutes * 60000;

    const statusBadge = (job) => {
        const s = job.status;
        if ((s === 'CONFIRMED' || s === 'PENDING') && !job.technicianId) return '<span class="st st-open">Open</span>';
        if (s === 'ASSIGNED' && job.awaitingAcceptance) return '<span class="st st-awaiting">Awaiting acceptance</span>';
        if (s === 'ASSIGNED') return '<span class="st st-assigned">Assigned</span>';
        if (s === 'IN_PROGRESS') return '<span class="st st-progress">In progress</span>';
        if (s === 'COMPLETED') return '<span class="st st-completed">Completed</span>';
        if (s === 'CANCELLED') return '<span class="st st-cancelled">Cancelled</span>';
        return `<span class="st">${esc(s)}</span>`;
    };

    const EVENT_LABELS = {
        CREATED: 'New job created',
        ASSIGNED_BY_ADMIN: 'Assigned by manager to',
        CLAIMED: 'Taken by',
        ACCEPTED: 'Accepted by',
        DECLINED: 'Declined by',
        RELEASED: 'Given back by',
        UNASSIGNED_BY_ADMIN: 'Removed by manager from',
        STARTED: 'Started by',
        COMPLETED: 'Completed by',
        CANCELLED: 'Cancelled'
    };

    const eventText = (e) => {
        let txt = `<strong>${esc(e.confirmationCode)}</strong> · ${EVENT_LABELS[e.type] || e.type}`;
        if (e.technicianName && e.type !== 'CREATED' && e.type !== 'CANCELLED') txt += ` <strong>${esc(e.technicianName)}</strong>`;
        if (e.note) txt += ` <span class="crm-muted">— ${esc(e.note)}</span>`;
        return txt;
    };

    const SOURCE_LABELS = {
        website: 'Website (direct)', 'google': 'Google search', 'google-ads': 'Google Ads',
        'google-business': 'Google Business / Maps', 'google-lsa': 'Google Local Services', 'bing': 'Bing', 'bing-ads': 'Bing Ads', yahoo: 'Yahoo',
        duckduckgo: 'DuckDuckGo', facebook: 'Facebook', instagram: 'Instagram', tiktok: 'TikTok', youtube: 'YouTube',
        yelp: 'Yelp', nextdoor: 'Nextdoor', thumbtack: 'Thumbtack', angi: 'Angi', homeadvisor: 'HomeAdvisor',
        craigslist: 'Craigslist', chatgpt: 'ChatGPT', phone: 'Phone call', referral: 'Referral', zapier: 'Zapier',
        lead: 'Lead', other: 'Other'
    };
    const SOURCE_ICONS = { google: '🔎', 'google-ads': '📢', 'google-lsa': '✅', 'google-business': '📍', facebook: '📘', instagram: '📸',
        yelp: '⭐', phone: '📞', website: '🌐', thumbtack: '📌', angi: '🏠', nextdoor: '🏘️' };
    const sourceLabel = (src) => SOURCE_LABELS[src || 'website'] || src;
    const sourceBadge = (src, detail) =>
        `<span class="src-badge" title="${esc(detail || '')}">${SOURCE_ICONS[src || 'website'] || '🔗'} ${esc(sourceLabel(src))}</span>`;

    const mapsLink = (lat, lng) => `https://www.google.com/maps?q=${lat},${lng}`;
    const directionsLink = (job) => 'https://www.google.com/maps/dir/?api=1&destination=' +
        encodeURIComponent([job.address, job.city, job.state, job.zipCode].filter(x => x && x !== '-').join(', '));

    async function api(url, options = {}, loginUrl) {
        const opts = { credentials: 'same-origin', ...options };
        if (opts.body && typeof opts.body !== 'string') {
            opts.body = JSON.stringify(opts.body);
            opts.headers = { 'Content-Type': 'application/json', ...(opts.headers || {}) };
        }
        const res = await fetch(url, opts);
        if (res.status === 401 || res.status === 403) {
            if (loginUrl) window.location.href = loginUrl;
            throw new Error('Not signed in');
        }
        const json = await res.json().catch(() => ({}));
        if (!res.ok || !json.success) {
            const fieldErrors = json.errors ? Object.values(json.errors).flat().join(', ') : '';
            throw new Error(fieldErrors || json.message || 'Request failed');
        }
        return json.data;
    }

    let toastTimer;
    function toast(msg, isError) {
        let el = document.querySelector('.crm-toast');
        if (!el) {
            el = document.createElement('div');
            el.className = 'crm-toast';
            document.body.appendChild(el);
        }
        el.textContent = msg;
        el.classList.toggle('error', !!isError);
        el.hidden = false;
        clearTimeout(toastTimer);
        toastTimer = setTimeout(() => { el.hidden = true; }, 3500);
    }

    /** Opens a <dialog>. onSubmit(form) may throw to show an error; resolves true when saved. */
    function dialog({ title, body, submitLabel = 'Save', onSubmit, wide }) {
        const dlg = document.createElement('dialog');
        dlg.className = 'crm-dialog';
        if (wide) dlg.style.width = 'min(760px, 94vw)';
        dlg.innerHTML = `
            <form method="dialog">
                <header><h3>${esc(title)}</h3><button type="button" class="crm-btn" data-close>✕</button></header>
                <div class="body">${body}<div class="crm-error" hidden></div></div>
                <footer>
                    <button type="button" class="crm-btn lg" data-close>Close</button>
                    ${onSubmit ? `<button type="submit" class="crm-btn lg primary">${esc(submitLabel)}</button>` : ''}
                </footer>
            </form>`;
        document.body.appendChild(dlg);
        const form = dlg.querySelector('form');
        const errorBox = dlg.querySelector('.crm-error');
        dlg.querySelectorAll('[data-close]').forEach(b => b.addEventListener('click', () => dlg.close()));
        dlg.addEventListener('close', () => dlg.remove());
        return new Promise((resolve) => {
            dlg.addEventListener('close', () => resolve(false), { once: true });
            form.addEventListener('submit', async (ev) => {
                ev.preventDefault();
                if (!onSubmit) return dlg.close();
                const btn = form.querySelector('button[type=submit]');
                btn.disabled = true;
                errorBox.hidden = true;
                try {
                    await onSubmit(form, dlg);
                    resolve(true);
                    dlg.close();
                } catch (e) {
                    errorBox.textContent = e.message;
                    errorBox.hidden = false;
                } finally {
                    btn.disabled = false;
                }
            });
            dlg.showModal();
        });
    }

    return { SOURCE_LABELS, sourceLabel, sourceBadge, esc, money, dateTime, schedule, ago, isRecent, statusBadge, eventText, mapsLink, directionsLink, api, toast, dialog };
})();
