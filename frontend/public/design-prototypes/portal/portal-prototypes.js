(function initPortalPrototype() {
  const shell = document.querySelector('.portal-shell');
  if (!shell) return;
  const toast = document.getElementById('toast');
  const signupToast = document.getElementById('signup-toast');
  let timer;
  const templates = [
    ['沪深300双均线趋势策略', '趋势跟踪', '中等', 'v3', '+12.50%', '-8.10%', '1.23'],
    ['中证500低波动轮动', '组合策略', '低', 'v1', '+9.20%', '-5.30%', '1.45'],
    ['银行股股息再投资', '价值研究', '低', 'v2', '+7.80%', '-3.90%', '1.61'],
  ];

  function showToast(message) {
    if (!toast) return;
    toast.textContent = message;
    toast.classList.add('show');
    window.clearTimeout(timer);
    timer = window.setTimeout(() => toast.classList.remove('show'), 2200);
  }

  function renderTemplates() {
    const target = document.querySelector('[data-templates]');
    if (!target) return;
    target.innerHTML = templates.map((item) => `<tr data-testid="template-row"><td class="template-name">${item[0]}</td><td>${item[1]}</td><td><span class="risk-tag ${item[2] === '低' ? 'low' : 'medium'}">${item[2]}</span></td><td><code>${item[3]}</code></td><td class="return-up">${item[4]}</td><td class="return-down">${item[5]}</td><td>${item[6]}</td></tr>`).join('');
    target.querySelectorAll('[data-testid="template-row"]').forEach((row) => row.addEventListener('click', () => openGate(row.querySelector('.template-name').textContent)));
  }

  function openGate(name) {
    const gate = document.querySelector('[data-testid="login-gate"]');
    if (!gate) { showToast(`已选择「${name}」，公开首页原型暂不进入真实模板详情`); return; }
    gate.querySelector('h2').textContent = `登录后继续研究「${name}」`;
    gate.classList.add('open');
    gate.setAttribute('aria-hidden', 'false');
    gate.querySelector('[data-close-gate]').focus();
  }

  function closeGate() {
    const gate = document.querySelector('[data-testid="login-gate"]');
    if (!gate) return;
    gate.classList.remove('open');
    gate.setAttribute('aria-hidden', 'true');
  }

  renderTemplates();
  document.querySelectorAll('[data-scroll]').forEach((button) => button.addEventListener('click', () => document.getElementById(button.dataset.scroll)?.scrollIntoView({ behavior: 'smooth' })));
  document.querySelectorAll('[data-action]').forEach((button) => button.addEventListener('click', () => {
    if (button.dataset.action === '免费开始研究') {
      if (signupToast) { signupToast.classList.add('show'); window.setTimeout(() => signupToast.classList.remove('show'), 2300); }
      return;
    }
    showToast(`${button.dataset.action}为公开门户原型交互，暂不连接真实业务`);
  }));
  document.querySelectorAll('[data-close-gate]').forEach((button) => button.addEventListener('click', closeGate));
  document.querySelector('[data-testid="login-gate"]')?.addEventListener('click', (event) => { if (event.target === event.currentTarget) closeGate(); });
  document.addEventListener('keydown', (event) => { if (event.key === 'Escape') closeGate(); });
})();
