// Element hiding for Usagi's built-in browser.
// The id/class survey follows uBlock Origin Lite's css-generic.js
// (https://github.com/uBlockOrigin/uBOL-home, GPL-3.0, Raymond Hill).
(function (key, specific, highly, lowly, exceptionList) {
	'use strict';
	if (window[key]) return;
	try {
		Object.defineProperty(window, key, { value: true });
	} catch (e) {
		return;
	}
	const root = document.documentElement;
	if (!root) return;
	const exceptions = new Set(exceptionList);
	const probe = document.createDocumentFragment();
	const isValid = s => {
		try {
			probe.querySelector(s);
			return true;
		} catch (e) {
			return false;
		}
	};
	const hide = selectors => {
		const list = [];
		for (const s of selectors) {
			if (s.length === 0 || exceptions.has(s) || !isValid(s)) continue;
			list.push(s);
		}
		if (list.length === 0) return;
		const style = document.createElement('style');
		style.textContent = list.join(',\n') + '{display:none!important;}';
		(document.head || document.documentElement).appendChild(style);
	};
	hide(specific);
	if (highly) hide(highly.split(',\n'));
	if (!lowly) return;

	// Must match uBOL's hash: http://www.cse.yorku.ca/~oz/hash.html#djb2
	const hashFromStr = (type, s) => {
		const len = s.length;
		const step = len + 7 >>> 3;
		let hash = (type << 5) + type ^ len;
		for (let i = 0; i < len; i += step) {
			hash = (hash << 5) + hash ^ s.charCodeAt(i);
		}
		return hash & 0xFFFF;
	};
	const seen = new Set();
	const pending = [];
	const take = (type, token) => {
		const hash = hashFromStr(type, token);
		if (seen.has(hash)) return;
		seen.add(hash);
		const selectors = lowly[hash];
		if (selectors !== undefined) pending.push(...selectors.split(',\n'));
	};
	const survey = node => {
		const id = node.id;
		if (typeof id === 'string' && id.length !== 0) take(0x23, id.trim());
		const cls = node.getAttribute ? node.getAttribute('class') : null;
		if (typeof cls === 'string') {
			for (const c of cls.split(' ')) {
				const token = c.trim();
				if (token.length !== 0) take(0x2E, token);
			}
		}
	};
	const surveyTree = el => {
		survey(el);
		if (el.firstElementChild === null) return;
		for (const n of el.querySelectorAll('[id],[class]')) survey(n);
	};
	const flush = () => {
		if (pending.length !== 0) hide(pending.splice(0));
	};
	surveyTree(root);
	flush();

	const queue = [];
	let timer;
	let lastChange = Date.now();
	const observer = new MutationObserver(mutations => {
		for (const m of mutations) {
			if (m.type === 'childList') {
				for (const n of m.addedNodes) {
					if (n.nodeType === 1) queue.push(n);
				}
			} else {
				survey(m.target);
			}
		}
		lastChange = Date.now();
		if (timer !== undefined) return;
		timer = setTimeout(() => {
			timer = undefined;
			for (const n of queue.splice(0)) surveyTree(n);
			flush();
		}, 64);
	});
	observer.observe(document, { attributes: true, attributeFilter: ['id', 'class'], childList: true, subtree: true });
	// Like uBOL, stop watching a page that has not changed for 30 seconds.
	const idle = () => {
		if (Date.now() - lastChange > 30000) {
			observer.disconnect();
		} else {
			setTimeout(idle, 30000);
		}
	};
	setTimeout(idle, 30000);
})
