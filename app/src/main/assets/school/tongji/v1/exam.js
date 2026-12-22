(function () {
  var issues = [];
  function clean(value) {
    return String(value || '').replace(/\u00a0/g, ' ').replace(/[ \t]+/g, ' ').replace(/\s*\n\s*/g, ' ').trim();
  }
  function issue(severity, code, message, row) {
    issues.push({ severity: severity, code: code, message: message, row: row == null ? null : row });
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
  function detailTable() {
    var headers = Array.prototype.slice.call(document.querySelectorAll('table.el-table__header'));
    for (var i = 0; i < headers.length; i++) {
      var texts = Array.prototype.slice.call(headers[i].querySelectorAll('th')).map(function (th) { return clean(th.innerText); });
      if (texts.indexOf('新课程序号') !== -1 && texts.indexOf('考试时间') !== -1 && texts.indexOf('考试地点') !== -1) {
        var root = headers[i].closest('.el-table');
        var body = root && root.querySelector('table.el-table__body');
        if (body) return { header: texts, body: body };
      }
    }
    return null;
  }
  var term = formValue('排考学期');
  var examType = formValue('考试类型');
  var totalText = '';
  var totals = Array.prototype.slice.call(document.querySelectorAll('.el-pagination__total')).filter(visible);
  if (totals.length) totalText = clean(totals[0].innerText);
  var totalMatch = totalText.match(/(\d+)/);
  var total = totalMatch ? parseInt(totalMatch[1], 10) : -1;
  var detail = detailTable();
  if (!detail) {
    issue('error', 'EXAM_TABLE_MISSING', '未找到考试列表');
    return { schema: 1, kind: 'exam', complete: false, term: term, examType: examType, total: total, rows: [], issues: issues };
  }
  var headerIndex = {};
  detail.header.forEach(function (name, index) { if (name && headerIndex[name] == null) headerIndex[name] = index; });
  ['新课程序号', '课程名称', '考试时间', '考试地点', '考试情况', '考试备注'].forEach(function (name) {
    if (headerIndex[name] == null) issue('error', 'EXAM_HEADER_MISSING', '考试列表缺少列：' + name);
  });
  var rows = Array.prototype.slice.call(detail.body.rows).map(function (tr, index) {
    var values = Array.prototype.slice.call(tr.cells).map(function (td) { return clean(td.innerText); });
    function field(name) { return headerIndex[name] == null ? '' : (values[headerIndex[name]] || ''); }
    return {
      index: index + 1,
      code: field('新课程序号'),
      name: field('课程名称'),
      time: field('考试时间'),
      location: field('考试地点'),
      status: field('考试情况'),
      note: field('考试备注')
    };
  });
  if (total < 0) issue('error', 'EXAM_TOTAL_MISSING', '未读取到分页总数');
  if (total !== rows.length) issue('error', 'INCOMPLETE_PAGINATION', '当前页条数与分页总数不一致');
  if (term === '') issue('error', 'TERM_MISSING', '未读取到排考学期');
  if (examType === '') issue('error', 'EXAM_TYPE_MISSING', '未读取到考试类型');
  var complete = !issues.some(function (item) { return item.severity === 'error'; });
  return { schema: 1, kind: 'exam', complete: complete, term: term, examType: examType, total: total, rows: rows, issues: issues };
})()
