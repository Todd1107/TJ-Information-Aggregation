(function () {
  function clean(value) {
    return String(value || '').replace(/\u00a0/g, ' ').replace(/[ \t]+/g, ' ').replace(/\s*\n\s*/g, ' ').trim();
  }
  function visible(element) {
    return !!(element && (element.offsetWidth || element.offsetHeight || element.getClientRects().length));
  }
  function formValue(labelText) {
    var labels = Array.prototype.slice.call(document.querySelectorAll('.el-form-item label')).filter(visible);
    for (var i = 0; i < labels.length; i++) {
      if (clean(labels[i].innerText).indexOf(labelText) !== -1) {
        var item = labels[i].closest('.el-form-item');
        var input = item && item.querySelector('input');
        if (input) return String(input.value || '').trim();
      }
    }
    var items = Array.prototype.slice.call(document.querySelectorAll('.el-form-item')).filter(visible);
    for (var j = 0; j < items.length; j++) {
      if (clean(items[j].innerText).indexOf(labelText) !== -1) {
        var fallbackInput = items[j].querySelector('input');
        if (fallbackInput) return String(fallbackInput.value || '').trim();
      }
    }
    return '';
  }
  function detailBody() {
    var headers = Array.prototype.slice.call(document.querySelectorAll('table.el-table__header'));
    for (var i = 0; i < headers.length; i++) {
      var texts = Array.prototype.slice.call(headers[i].querySelectorAll('th')).map(function (th) { return clean(th.innerText); });
      if (texts.indexOf('新课程序号') !== -1 && texts.indexOf('考试时间') !== -1 && texts.indexOf('考试地点') !== -1) {
        var root = headers[i].closest('.el-table');
        return root && root.querySelector('table.el-table__body');
      }
    }
    return null;
  }
  var term = formValue('排考学期');
  var examType = formValue('考试类型');
  var body = detailBody();
  var rows = body ? body.rows.length : 0;
  var loading = Array.prototype.slice.call(document.querySelectorAll('.el-loading-mask')).filter(visible).length;
  var totalText = '';
  var totals = Array.prototype.slice.call(document.querySelectorAll('.el-pagination__total')).filter(visible);
  if (totals.length) totalText = clean(totals[0].innerText);
  var totalMatch = totalText.match(/(\d+)/);
  var total = totalMatch ? parseInt(totalMatch[1], 10) : -1;
  var ready = !!body && term !== '' && examType !== '' && loading === 0 && total >= 0 && (rows > 0 ? total === rows : total === 0);
  return {
    ready: ready,
    empty: ready && rows === 0,
    reason: !body ? '未找到考试列表' : (loading > 0 ? '页面仍在加载' : (!totalMatch ? '尚未读取到分页总数' : (total !== rows ? '分页尚未加载完整' : ''))),
    termLabel: term,
    examType: examType,
    rows: rows,
    total: total
  };
})()
