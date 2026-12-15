const API = '/api';
const BOOKING_STEP_LABELS = ['Service', 'Details', 'Schedule', 'Confirm'];
let currentStep = 1;
let selectedAppliances = [];
let step1AdvanceTimer = null;
let allServices = [];
let loggedInCustomer = null;

// ---- Marketing attribution: remember where the visitor came from (Google, Facebook, other site...) ----
const ATTRIBUTION_KEY = 'drfix.attribution';
const ATTRIBUTION_TTL_MS = 30 * 24 * 60 * 60 * 1000;

function captureAttribution() {
    try {
        const params = new URLSearchParams(location.search);
        const data = {};
        ['utm_source', 'utm_medium', 'utm_campaign', 'utm_term', 'utm_content', 'gclid', 'gbraid', 'wbraid', 'fbclid', 'msclkid']
            .forEach(k => { if (params.get(k)) data[k] = params.get(k).slice(0, 200); });
        let referrerHost = '';
        try { referrerHost = document.referrer ? new URL(document.referrer).host : ''; } catch (e) { /* ignore */ }
        if (referrerHost && referrerHost !== location.host) data.referrer = document.referrer.slice(0, 300);

        // Only overwrite the stored channel when this visit actually came from somewhere (not a direct/internal visit).
        if (Object.keys(data).length) {
            data.landing = (location.pathname + location.search).slice(0, 200);
            data.at = Date.now();
            localStorage.setItem(ATTRIBUTION_KEY, JSON.stringify(data));
        }
    } catch (e) { /* storage disabled */ }
}

function getAttribution() {
    try {
        const data = JSON.parse(localStorage.getItem(ATTRIBUTION_KEY) || 'null');
        if (!data || Date.now() - data.at > ATTRIBUTION_TTL_MS) return {};
        const { at, ...rest } = data;
        return rest;
    } catch (e) {
        return {};
    }
}

captureAttribution();

document.addEventListener('DOMContentLoaded', () => {
    initNavbar();
    initMobileMenu();
    initFAQ();
    initServiceTabs();
    loadServices();
    initBookingForm();
    initContactForm();
    initDatePicker();
    initAccountNav().then(customer => { loggedInCustomer = customer; });
});

/* ===== Navbar scroll ===== */
function initNavbar() {
    const navbar = document.getElementById('navbar');
    window.addEventListener('scroll', () => {
        navbar.classList.toggle('scrolled', window.scrollY > 20);
    });
}

function initMobileMenu() {
    const toggle = document.getElementById('mobileToggle');
    const links = document.getElementById('navLinks');
    if (!toggle || !links) return;
    toggle.addEventListener('click', () => links.classList.toggle('open'));
    links.querySelectorAll('a').forEach(a => {
        a.addEventListener('click', () => links.classList.remove('open'));
    });
}

/* ===== FAQ Accordion ===== */
function initFAQ() {
    document.querySelectorAll('.faq-question').forEach(btn => {
        btn.addEventListener('click', () => {
            const item = btn.parentElement;
            const wasOpen = item.classList.contains('open');
            document.querySelectorAll('.faq-item').forEach(i => i.classList.remove('open'));
            if (!wasOpen) item.classList.add('open');
        });
    });
}

/* ===== Services ===== */
async function loadServices(category = '') {
    const url = category ? `${API}/services?category=${category}` : `${API}/services`;
    try {
        const res = await fetch(url);
        const json = await res.json();
        allServices = json.data || [];
        renderServices(allServices);
        renderApplianceSelect(allServices);
    } catch (e) {
        console.error('Failed to load services', e);
    }
}

function renderServices(services) {
    const grid = document.getElementById('servicesGrid');
    grid.innerHTML = services.map(s => `
        <div class="service-card" onclick="selectApplianceAndBook('${s.name}')">
            <div class="service-icon">${s.icon}</div>
            <h3>${s.name}</h3>
            <p>${s.description}</p>
            <span class="service-tag">${s.category}</span>
        </div>
    `).join('');
}

function renderApplianceSelect(services) {
    const container = document.getElementById('applianceSelect');
    container.innerHTML = services.map(s => {
        const selected = selectedAppliances.includes(s.name) ? ' selected' : '';
        const safeName = escapeJsString(s.name);
        return `
        <div class="appliance-option${selected}" data-name="${escapeAttr(s.name)}" onclick="selectAppliance(this, '${safeName}')">
            <div class="appliance-icon">${s.icon}</div>
            <div class="appliance-name">${escapeHtml(s.name)}</div>
        </div>`;
    }).join('');
    updateStep1Continue();
}

function initServiceTabs() {
    document.querySelectorAll('#serviceTabs .tab').forEach(tab => {
        tab.addEventListener('click', () => {
            document.querySelectorAll('#serviceTabs .tab').forEach(t => t.classList.remove('active'));
            tab.classList.add('active');
            loadServices(tab.dataset.category);
        });
    });
}

function selectAppliance(el, name) {
    if (step1AdvanceTimer) {
        clearTimeout(step1AdvanceTimer);
        step1AdvanceTimer = null;
    }

    if (el.classList.contains('selected')) {
        el.classList.remove('selected');
        selectedAppliances = selectedAppliances.filter(item => item !== name);
    } else {
        el.classList.add('selected');
        selectedAppliances.push(name);
    }

    updateStep1Continue();

    if (selectedAppliances.length === 1 && currentStep === 1) {
        step1AdvanceTimer = setTimeout(() => {
            if (selectedAppliances.length === 1 && currentStep === 1) {
                nextStep(2);
            }
        }, 4000);
    }
}

function getSelectedApplianceLabel() {
    return selectedAppliances.join(', ');
}

function updateStep1Continue() {
    const btn = document.getElementById('step1Next');
    const hint = document.getElementById('serviceSelectionHint');
    const count = selectedAppliances.length;

    if (btn) btn.disabled = count === 0;

    if (hint) {
        if (count > 1) {
            hint.hidden = false;
            hint.textContent = `${count} services selected — press Continue when ready.`;
        } else {
            hint.hidden = true;
            hint.textContent = '';
        }
    }
}

function selectApplianceAndBook(name) {
    openBookingModal();
    setTimeout(() => {
        const option = document.querySelector(`.appliance-option[data-name="${name}"]`);
        if (option) selectAppliance(option, name);
    }, 100);
}

/* ===== Booking Modal ===== */
async function openBookingModal() {
    loggedInCustomer = await fetchLoggedInCustomer();

    document.getElementById('bookingModal').classList.add('active');
    document.body.style.overflow = 'hidden';
    resetBookingForm();
    if (loggedInCustomer) {
        applyCustomerProfileToBookingForm(loggedInCustomer);
    }
    const signedInHint = document.getElementById('signedInHint');
    if (signedInHint) signedInHint.hidden = !loggedInCustomer;
}

function closeBookingModal() {
    document.getElementById('bookingModal').classList.remove('active');
    document.body.style.overflow = '';
}

function resetBookingForm() {
    currentStep = 1;
    selectedAppliances = [];
    if (step1AdvanceTimer) {
        clearTimeout(step1AdvanceTimer);
        step1AdvanceTimer = null;
    }
    document.getElementById('bookingForm').reset();
    document.getElementById('bookingForm').hidden = false;
    document.getElementById('bookingSuccess').hidden = true;
    document.getElementById('bookingSteps').hidden = false;
    document.getElementById('viewBookingsBtn').hidden = true;
    document.getElementById('preferredTime').value = '';
    document.getElementById('timeSlots').innerHTML = '<p class="slots-hint">Select a date to see available times</p>';
    document.querySelectorAll('.appliance-option').forEach(o => o.classList.remove('selected'));
    document.getElementById('step3Next').disabled = true;
    updateStep1Continue();
    updateSteps(1);
    showPanel(1);
}

function nextStep(step) {
    if (step === 2 && selectedAppliances.length === 0) {
        showToast('Please select at least one service', 'error');
        return;
    }
    if (step === 3 && !validateStep2()) return;
    if (step === 4) {
        if (!document.getElementById('preferredTime').value) {
            showToast('Please select a time slot', 'error');
            return;
        }
        renderSummary();
    }
    currentStep = step;
    updateSteps(step);
    showPanel(step);
}

function prevStep(step) {
    currentStep = step;
    updateSteps(step);
    showPanel(step);
}

function updateSteps(active) {
    document.querySelectorAll('.booking-steps .step').forEach(s => {
        const num = parseInt(s.dataset.step);
        s.classList.remove('active', 'completed');
        if (num === active) s.classList.add('active');
        else if (num < active) s.classList.add('completed');
    });
    const titleEl = document.getElementById('bookingStepTitle');
    if (titleEl) {
        titleEl.textContent = BOOKING_STEP_LABELS[active - 1] || '';
    }
}

function showPanel(num) {
    document.querySelectorAll('.booking-panel').forEach(p => {
        p.classList.toggle('active', parseInt(p.dataset.panel) === num);
    });
    const form = document.getElementById('bookingForm');
    if (form) form.scrollTop = 0;
}

function validateStep2() {
    const phone = document.getElementById('bookingForm').querySelector('[name="phone"]');
    if (!phone.value.trim()) {
        phone.focus();
        showToast('Please enter your phone number', 'error');
        return false;
    }
    return true;
}

function renderSummary() {
    const form = document.getElementById('bookingForm');
    const fd = new FormData(form);
    const date = fd.get('preferredDate');
    const time = fd.get('preferredTime');
    const addressParts = [fd.get('address'), fd.get('city'), fd.get('state'), fd.get('zipCode')]
        .map(v => (v || '').trim())
        .filter(Boolean);
    const addressLine = addressParts.length
        ? `<div class="summary-row"><span class="label">Address</span><span class="value">${escapeHtml(addressParts.join(', '))}</span></div>`
        : '';
    document.getElementById('bookingSummary').innerHTML = `
        <div class="summary-row"><span class="label">Service${selectedAppliances.length > 1 ? 's' : ''}</span><span class="value">${escapeHtml(getSelectedApplianceLabel())}</span></div>
        <div class="summary-row"><span class="label">Phone</span><span class="value">${escapeHtml(fd.get('phone'))}</span></div>
        ${addressLine}
        <div class="summary-row"><span class="label">Date</span><span class="value">${formatDate(date)}</span></div>
        <div class="summary-row"><span class="label">Time</span><span class="value">${formatTime(time)}</span></div>
        ${fd.get('description') ? `<div class="summary-row"><span class="label">Issue</span><span class="value">${escapeHtml(fd.get('description'))}</span></div>` : ''}
    `;
}

function initDatePicker() {
    const input = document.getElementById('preferredDate');
    const today = new Date();
    input.min = today.toISOString().split('T')[0];

    const max = new Date();
    max.setDate(max.getDate() + 30);
    input.max = max.toISOString().split('T')[0];

    input.addEventListener('change', () => loadTimeSlots(input.value));
}

async function loadTimeSlots(date) {
    const container = document.getElementById('timeSlots');
    container.innerHTML = '<p class="slots-loading">Loading available slots...</p>';
    document.getElementById('preferredTime').value = '';
    document.getElementById('step3Next').disabled = true;

    try {
        const res = await fetch(`${API}/bookings/slots?date=${date}`);
        const json = await res.json();
        const slots = json.data || [];

        if (slots.length === 0) {
            container.innerHTML = '<p class="slots-hint">No slots available for this date. Please choose another date.</p>';
            return;
        }

        container.innerHTML = slots.map(slot => `
            <div class="time-slot" onclick="selectTimeSlot(this, '${slot}')">${formatTime(slot)}</div>
        `).join('');
    } catch (e) {
        container.innerHTML = '<p class="slots-hint">Failed to load slots. Please try again.</p>';
    }
}

function selectTimeSlot(el, time) {
    document.querySelectorAll('.time-slot').forEach(s => s.classList.remove('selected'));
    el.classList.add('selected');
    document.getElementById('preferredTime').value = time;
    document.getElementById('step3Next').disabled = false;
}

function initBookingForm() {
    document.getElementById('bookingForm').addEventListener('submit', async (e) => {
        e.preventDefault();
        const btn = document.getElementById('submitBooking');
        btn.disabled = true;
        btn.textContent = 'Confirming...';

        const form = document.getElementById('bookingForm');
        const fd = new FormData(form);

        const payload = {
            phone: fd.get('phone'),
            applianceType: getSelectedApplianceLabel(),
            preferredDate: fd.get('preferredDate'),
            preferredTime: fd.get('preferredTime'),
            description: fd.get('description') || '',
            address: fd.get('address') || '',
            city: fd.get('city') || '',
            state: fd.get('state') || '',
            zipCode: fd.get('zipCode') || '',
            attribution: getAttribution()
        };

        try {
            const res = await fetch(`${API}/bookings`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'same-origin',
                body: JSON.stringify(payload)
            });
            const json = await res.json();

            if (json.success) {
                showBookingSuccess(json.data);
            } else {
                const msg = json.errors
                    ? Object.values(json.errors).flat().join(', ')
                    : json.message;
                showToast(msg, 'error');
            }
        } catch (err) {
            showToast('Failed to submit booking. Please try again.', 'error');
        } finally {
            btn.disabled = false;
            btn.textContent = 'Confirm Booking';
        }
    });

    document.getElementById('bookingModal').addEventListener('click', (e) => {
        if (e.target.classList.contains('modal-overlay')) closeBookingModal();
    });
}

function showBookingSuccess(data) {
    document.getElementById('bookingForm').hidden = true;
    document.getElementById('bookingSteps').hidden = true;
    const success = document.getElementById('bookingSuccess');
    success.hidden = false;

    const addressParts = [data.address, data.city, data.state, data.zipCode]
        .filter(v => v && v !== '-');
    const addressHtml = addressParts.length
        ? `<div class="summary-row"><span class="label">Address</span><span class="value">${escapeHtml(addressParts.join(', '))}</span></div>`
        : '';

    document.getElementById('confirmationDetails').innerHTML = `
        <div class="confirmation-code">${escapeHtml(data.confirmationCode)}</div>
        <div class="summary-row"><span class="label">Appliance</span><span class="value">${escapeHtml(data.applianceType)}</span></div>
        <div class="summary-row"><span class="label">Phone</span><span class="value">${escapeHtml(data.phone)}</span></div>
        ${addressHtml}
        <div class="summary-row"><span class="label">Date</span><span class="value">${formatDate(data.preferredDate)}</span></div>
        <div class="summary-row"><span class="label">Time</span><span class="value">${formatTime(data.preferredTime)}</span></div>
        ${data.description ? `<div class="summary-row"><span class="label">Issue</span><span class="value">${escapeHtml(data.description)}</span></div>` : ''}
    `;

    const successMessage = document.getElementById('bookingSuccessMessage');
    if (data.emailSent) {
        if (successMessage) {
            successMessage.textContent = 'Booking confirmed! Our team was notified by email automatically.';
        }
        showToast('Booking confirmed — email sent', 'success');
    } else if (data.ownerNotified && data.notifyChannel === 'sms') {
        if (successMessage) {
            successMessage.textContent = 'Booking confirmed! Our team was notified by text message.';
        }
        showToast('Booking confirmed — notification sent', 'success');
    } else if (data.ownerNotified) {
        if (successMessage) {
            successMessage.textContent = 'Booking confirmed! Our team was notified via Telegram.';
        }
        showToast('Booking confirmed — notification sent', 'success');
    } else {
        if (successMessage) {
            successMessage.textContent = 'Booking confirmed! Our team will contact you soon.';
        }
        showToast('Booking saved successfully', 'success');
    }

    const accountBtn = document.getElementById('viewBookingsBtn');
    if (accountBtn) accountBtn.hidden = !loggedInCustomer;
}

function escapeHtml(str) {
    if (str == null) return '';
    return String(str)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;');
}

function escapeAttr(str) {
    return escapeHtml(str).replace(/'/g, '&#39;');
}

function escapeJsString(str) {
    return String(str).replace(/\\/g, '\\\\').replace(/'/g, "\\'");
}

/* ===== Contact Form ===== */
function initContactForm() {
    document.getElementById('contactForm').addEventListener('submit', async (e) => {
        e.preventDefault();
        const feedback = document.getElementById('contactFeedback');
        const form = e.target;
        const fd = new FormData(form);

        const payload = {
            fullName: fd.get('fullName'),
            phone: fd.get('phone'),
            email: fd.get('email'),
            message: fd.get('message')
        };

        try {
            const res = await fetch(`${API}/contact`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(payload)
            });
            const json = await res.json();

            if (json.success) {
                feedback.className = 'form-feedback success';
                feedback.textContent = 'Message sent! We\'ll get back to you soon.';
                form.reset();
            } else {
                feedback.className = 'form-feedback error';
                feedback.textContent = json.message || 'Failed to send message.';
            }
        } catch (err) {
            feedback.className = 'form-feedback error';
            feedback.textContent = 'Failed to send message. Please try again.';
        }
    });
}

/* ===== Utilities ===== */
function formatDate(dateStr) {
    if (!dateStr) return '';
    const d = new Date(dateStr + 'T00:00:00');
    return d.toLocaleDateString('en-US', { weekday: 'long', month: 'long', day: 'numeric', year: 'numeric' });
}

function formatTime(timeStr) {
    if (!timeStr) return '';
    const [h, m] = timeStr.split(':');
    const hour = parseInt(h);
    const ampm = hour >= 12 ? 'PM' : 'AM';
    const h12 = hour % 12 || 12;
    return `${h12}:${m} ${ampm}`;
}

function showToast(message, type = 'success') {
    const toast = document.getElementById('toast');
    toast.textContent = message;
    toast.className = `toast ${type} show`;
    setTimeout(() => toast.classList.remove('show'), 4000);
}

function applyCustomerProfileToBookingForm(profile) {
    const form = document.getElementById('bookingForm');
    if (!form || !profile) return;

    const phone = form.querySelector('[name="phone"]');
    if (phone && profile.phone) phone.value = profile.phone;
}

async function loadCustomerProfileForBooking() {
    if (!loggedInCustomer) {
        loggedInCustomer = await fetchLoggedInCustomer();
    }
    applyCustomerProfileToBookingForm(loggedInCustomer);
}
