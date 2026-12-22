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
      if (texts.indexOf('新课程序号') !== -1 && texts.indexOf('课程名称') !== -1 && texts.indexOf('上课时间') !== -1) {
        var root = headers[i].closest('.el-table');
        return root && root.querySelector('table.el-table__body');
      }
    }
    return null;
  }
  var table = document.querySelector('table.classTimeTable');
  var term = formValue('学年学期');
  var detail = detailBody();
  var periodRows = table ? Math.max(0, table.rows.length - 1) : 0;
  var detailRows = detail ? detail.rows.length : 0;
  var loading = Array.prototype.slice.call(document.querySelectorAll('.el-loading-mask')).filter(visible).length;
  var headerOk = !!(table && table.rows[0] && table.rows[0].cells.length >= 8);
  var ready = headerOk && periodRows === 11 && !!term && detailRows > 0 && loading === 0;
  var reason = !table ? '未找到周课表' : (!term ? '未读取到学年学期' : (detailRows === 0 ? '课程明细尚未加载' : (loading > 0 ? '页面仍在加载' : (periodRows !== 11 ? '节次数与校历不一致' : ''))));
  return { ready: ready, reason: reason, termLabel: term, gridRows: periodRows, detailRows: detailRows };
})()
