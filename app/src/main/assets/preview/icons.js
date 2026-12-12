// Icons share the same 24-unit grid and inherit the foreground color.
const paths = {
  today: '<rect x="3" y="5" width="18" height="16" rx="3"/><path d="M7 3v4m10-4v4M3 10h18m-14 4h4"/>',
  leads: '<circle cx="10" cy="8" r="3.4"/><path d="M3.5 20v-2a6.5 6.5 0 0 1 13 0v2m-.8-15a3.3 3.3 0 0 1 0 6.2m2.5 2.2a5.3 5.3 0 0 1 3 4.8V20"/>',
  tasks: '<rect x="4" y="4" width="16" height="16" rx="3"/><path d="m8 12 2.5 2.5 5.5-6"/>',
  review: '<path d="m3 13.5 3.4-8h11.2l3.4 8V19a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 19z"/><path d="M3 14h5l1.5 3h5l1.5-3h5"/>',
  phone: '<path d="M20.3 16.2v2.7a1.7 1.7 0 0 1-1.9 1.7A17.5 17.5 0 0 1 3.4 5.5 1.7 1.7 0 0 1 5.1 3.7h2.6l1.5 4.5-1.8 1.6a13.1 13.1 0 0 0 6.9 6.9l1.6-1.8z"/>',
  message: '<path d="M20.5 14.2a3 3 0 0 1-3 3h-8l-5.8 4v-4.8A3 3 0 0 1 3 14.2V6.8a3 3 0 0 1 3-3h11.5a3 3 0 0 1 3 3z"/><path d="M7.8 8.6h7.9m-7.9 4h5.4"/>',
  arrow: '<path d="M4 12h15m-5.7-6L19.5 12l-6.2 6"/>',
  northeast: '<path d="M6 18 18 6M7 6h11v11"/>',
  back: '<path d="m12 5-7 7 7 7M5 12h15"/>',
  right: '<path d="m9 6 6 6-6 6"/>',
  down: '<path d="m6 9 6 6 6-6"/>',
  check: '<path d="m4.5 12 5 5L19.5 6.5"/>',
  clock: '<circle cx="12" cy="12" r="8.5"/><path d="M12 6.6v5.5l3.4 2"/>',
  search: '<circle cx="10.5" cy="10.5" r="6.5"/><path d="m15.2 15.2 5.3 5.3"/>',
  lock: '<rect x="5" y="10" width="14" height="11" rx="2.5"/><path d="M8 10V7a4 4 0 0 1 8 0v3m-4 4v2.5"/>',
  link: '<path d="m9.5 13.5 5-5m-7 1-2.5 2.6a4 4 0 1 0 5.6 5.6l2.6-2.6m-2.5-6.2 2.7-2.7A4 4 0 0 1 19 11.8l-2.6 2.6"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  moon: '<path d="M20.5 14.5A8.8 8.8 0 0 1 9.5 3.6 8.8 8.8 0 1 0 20.5 14.5Z"/>',
  person: '<circle cx="12" cy="8" r="3.5"/><path d="M5 20v-1.5a7 7 0 0 1 14 0V20"/>',
  dots: '<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>',
  edit: '<path d="m4 20 4.6-.8L20 7.8l-3.8-3.7L4.9 15.4zm10-13.6 3.8 3.7"/>'
};
function icon(name, size = 22) {
  return '<svg aria-hidden="true" width="' + size + '" height="' + size +
    '" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">' +
    paths[name] + '</svg>';
}
