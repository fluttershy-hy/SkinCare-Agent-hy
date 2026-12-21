const notice = '产品资料来自 Open Beauty Facts；商家、价格、库存、运费及税费为模拟数据，仅用于功能演示。';
function element(tag, text, className) {
  const node = document.createElement(tag);
  if (text != null) node.textContent = String(text);
  if (className) node.className = className;
  return node;
}
const statuses = {AVAILABLE: '模拟可配送', OUT_OF_STOCK: '模拟缺货', UNDELIVERABLE: '模拟不可配送', OVER_BUDGET: '超过本次预算', STALE_SPECIFICATION: '规格变化，报价失效'};
const amount = value => new Intl.NumberFormat('zh-CN', {style: 'currency', currency: 'CNY'}).format(value);
export function appendRecommendations(report, container) {
  if (!report?.collaboration || !Array.isArray(report.results) || !report.results.length) return;
  const collaboration = report.collaboration;
  const section = element('section', null, 'recommendations');
  section.append(element('p', notice, 'recommendation-notice'));
  const products = new Map((collaboration.products || []).map(product => [product.id, product]));
  for (const result of report.results.slice(0, 5)) {
    const candidate = result.candidate;
    const facts = products.get(candidate.id);
    const card = element('article', null, 'recommendation-card');
    card.append(element('h3', candidate.name));
    card.append(element('p', `${facts?.brands || '品牌未知'} · ${candidate.quantity || '规格未知'}`));
    const label = {PASS: '通过本轮已检查条件', UNKNOWN: '资料待核实', FAIL: '已排除，不作为本轮推荐'}[result.status];
    card.append(element('strong', label));
    for (const check of result.checks || []) {
      if (check.status !== 'PASS') card.append(element('p', `${check.constraint}：${check.reason}`));
    }
    try {
      const url = new URL(candidate.url);
      if (url.protocol === 'https:') {
        const link = element('a', '查看产品资料来源'); link.href = url.href; link.target = '_blank'; link.rel = 'noopener noreferrer'; card.append(link);
      }
    } catch { /* 没有可打开的来源时保留事实说明。 */ }
    if (facts) {
      const ingredients = element('details'); ingredients.append(element('summary', '查看成分原文（完整性未经核实）'));
      ingredients.append(element('p', facts.ingredientsRaw || '原始成分文本缺失或未识别'));
      card.append(ingredients);
      card.append(element('p', `来源更新：${facts.sourceUpdatedAt || '未知'} · 导入时间：${facts.importedAt || '未知'}`));
    }
    const quotes = (collaboration.quotes || []).filter(quote => quote.productId === candidate.id);
    if (!quotes.length) card.append(element('p', '没有已计算的模拟报价，不能确认库存、配送或到手预算。'));
    for (const quote of quotes) {
      const detail = element('details');
      detail.append(element('summary', `${quote.seller} · ${statuses[quote.status] || quote.status} · 模拟总价 ${amount(quote.total)}`));
      const list = element('dl');
      for (const [name, value] of [
        ['模拟单价', amount(quote.unitPrice)], ['模拟库存', quote.stock], ['发货仓', `${quote.warehouseId}（${quote.warehouseRegion}）`], ['商品小计', amount(quote.subtotal)], ['优惠', amount(quote.discount)], ['模拟运费', amount(quote.shipping)],
        ['模拟税费', amount(quote.tax)], ['最终总价', amount(quote.total)],
        ['数量', quote.quantity], ['收货区域', quote.destination], ['模拟物流重量', `${quote.simulatedLogisticsWeightG} g`],
        ['计税口径', quote.taxBasis], ['规则版本', quote.ruleVersion]
      ]) { list.append(element('dt', name), element('dd', value)); }
      detail.append(list); card.append(detail);
    }
    section.append(card);
  }
  container.append(section);
}
