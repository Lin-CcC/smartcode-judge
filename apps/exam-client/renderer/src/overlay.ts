const list = document.getElementById('overlay-processes');

window.scjOverlay.onUpdate(({ processNames }) => {
  if (!list) return;
  list.innerHTML = '';
  for (const name of processNames.slice(0, 10)) {
    const li = document.createElement('li');
    li.textContent = name;
    list.append(li);
  }
});
