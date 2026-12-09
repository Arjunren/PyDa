const menu = document.querySelector('.menu');
const nav = document.querySelector('#nav');
function setMenu(open) {
  nav.classList.toggle('open', open);
  menu.setAttribute('aria-expanded', String(open));
  menu.setAttribute('aria-label', open ? 'Close navigation' : 'Open navigation');
}
document.documentElement.classList.add('js');
menu.addEventListener('click', () => setMenu(!nav.classList.contains('open')));
nav.addEventListener('click', () => setMenu(false));
document.addEventListener('keydown', e => { if(e.key==='Escape' && nav.classList.contains('open')) {setMenu(false); menu.focus();} });
const views = [
  ['editor','Code editor','Edit main.py and see the script’s output in the split terminal.','Field Notes open in the PyDa editor with a completed Python run'],
  ['terminal','Terminal sessions','Inspect the actual output of main.py, including the three readings returned by SQLite.','PyDa terminal showing the North, Ridge and Valley readings'],
  ['database','Database manager','Inspect the field.db file and its readings table from the same project.','Local SQLite database and table summary in PyDa']
];
const controls = document.querySelector('.view-controls');
controls.hidden = false;
controls.addEventListener('click', event => {
  const button = event.target.closest('button[data-view]');
  if(!button) return;
  const [file,title,description,alt] = views[Number(button.dataset.view)];
  for(const item of controls.querySelectorAll('button')) item.setAttribute('aria-pressed',String(item===button));
  const img = document.querySelector('#view-image');
  img.src = 'site/assets/'+file+'.webp'; img.alt = alt;
  document.querySelector('#view-name').textContent=title;
  document.querySelector('#view-desc').textContent=description;
  document.querySelector('#full-image').href=img.src;
});
if ('IntersectionObserver' in window && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
  const observer = new IntersectionObserver(entries => {
    for (const entry of entries) if (entry.isIntersecting) {
      entry.target.classList.add('shown'); observer.unobserve(entry.target);
    }
  },{threshold:0.08});
  for (const el of document.querySelectorAll('.reveal')) {el.classList.add('waiting'); observer.observe(el);}
}
