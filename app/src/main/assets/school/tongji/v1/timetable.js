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
  function parseWeeks(raw) {
    var result = {};
    raw.split(',').forEach(function (part) {
      part = part.trim();
      var range = part.match(/^(\d+)\s*-\s*(\d+)$/);
      if (range) {
        var first = parseInt(range[1], 10);
        var last = parseInt(range[2], 10);
        if (!(first >= 1 && last >= first && last <= 30)) throw new Error('invalid week range');
        for (var i = first; i <= last; i++) result[i] = true;
      } else if (/^\d+$/.test(part)) {
        var week = parseInt(part, 10);
        if (!(week >= 1 && week <= 30)) throw new Error('invalid week');
        result[week] = true;
      } else {
        throw new Error('invalid week token');
      }
    });
    return Object.keys(result).map(Number).sort(function (a, b) { return a - b; });
  }
  function parseMeetingText(text) {
    var match = text.match(/^(.*)\[([^\]]+)\]\s*(.*)$/);
    if (!match) return null;
    var prefix = match[1].trim();
    var weeks = parseWeeks(match[2]);
    var room = match[3].trim();
    var codeMatch = prefix.match(/^(.*)\(([A-Z0-9_-]{2,32})\)$/);
    if (!codeMatch) return null;
    var before = codeMatch[1].trim();
    var idPattern = /\(\d{5}\)/g;
    var lastEnd = -1;
    var idMatch;
    while ((idMatch = idPattern.exec(before)) !== null) lastEnd = idMatch.index + idMatch[0].length;
    if (lastEnd < 0) return null;
    return {
      courseCode: codeMatch[2],
      courseName: before.slice(lastEnd).trim(),
      teacher: before.slice(0, lastEnd).trim(),
      room: room,
      weeks: weeks
    };
  }
  function detailTable() {
    var headers = Array.prototype.slice.call(document.querySelectorAll('table.el-table__header'));
    for (var i = 0; i < headers.length; i++) {
      var texts = Array.prototype.slice.call(headers[i].querySelectorAll('th')).map(function (th) { return clean(th.innerText); });
      if (texts.indexOf('新课程序号') !== -1 && texts.indexOf('课程名称') !== -1 && texts.indexOf('上课时间') !== -1) {
        var root = headers[i].closest('.el-table');
        var body = root && root.querySelector('table.el-table__body');
        if (body) return { header: texts, body: body };
      }
    }
    return null;
  }
  var term = formValue('学年学期');
  var table = document.querySelector('table.classTimeTable');
  var evidence = { gridRows: 0, gridDays: 0, gridEntries: 0, detailRows: 0, weeklyDetailRows: 0, skippedNonWeekly: 0 };
  if (!table) {
    issue('error', 'GRID_MISSING', '未找到周课表');
    return { schema: 1, kind: 'timetable', complete: false, term: term, courses: [], meetings: [], issues: issues, evidence: evidence };
  }
  var periodRows = Math.max(0, table.rows.length - 1);
  evidence.gridRows = periodRows;
  evidence.gridDays = Math.max(0, (table.rows[0] ? table.rows[0].cells.length : 1) - 1);
  var expectedHeader = ['节次/周次', '周一', '周二', '周三', '周四', '周五', '周六', '周日'];
  var actualHeader = table.rows[0] ? Array.prototype.slice.call(table.rows[0].cells).map(function (td) { return clean(td.innerText); }) : [];
  if (actualHeader.join('|') !== expectedHeader.join('|')) {
    issue('error', 'GRID_HEADER_INVALID', '周课表表头与预期不一致');
  }
  if (periodRows !== 11) issue('error', 'GRID_INCOMPLETE', '节次数与校历不一致');
  if (evidence.gridDays !== 7) issue('error', 'GRID_INCOMPLETE', '星期列不是 7 天');

  var occupied = [];
  for (var r = 0; r <= periodRows; r++) {
    occupied.push([false, false, false, false, false, false, false, false]);
  }
  var meetings = [];
  for (var rowIndex = 1; rowIndex <= periodRows; rowIndex++) {
    var cells = Array.prototype.slice.call(table.rows[rowIndex].cells).slice(1);
    var column = 1;
    for (var cellIndex = 0; cellIndex < cells.length; cellIndex++) {
      var td = cells[cellIndex];
      while (column <= 7 && occupied[rowIndex][column]) column++;
      if (column > 7) {
        issue('error', 'GRID_OVERFLOW', '周网格列数超出范围', rowIndex);
        break;
      }
      var rowSpan = td.rowSpan || 1;
      var colSpan = td.colSpan || 1;
      var lastRow = rowIndex + rowSpan - 1;
      if (lastRow > periodRows || column + colSpan - 1 > 7) {
        issue('error', 'GRID_SPAN_INVALID', '课程单元格跨出了周网格', rowIndex);
      }
      for (var rr = rowIndex; rr <= Math.min(lastRow, periodRows); rr++) {
        for (var cc = column; cc < Math.min(column + colSpan, 8); cc++) occupied[rr][cc] = true;
      }
      var entryNodes = Array.prototype.slice.call(td.querySelectorAll('.el-popover__reference > div'));
      for (var n = 0; n < entryNodes.length; n++) {
        var text = clean(entryNodes[n].innerText);
        if (!text) continue;
        var parsed;
        try {
          parsed = parseMeetingText(text);
        } catch (error) {
          parsed = null;
        }
        if (!parsed) {
          issue('error', 'ENTRY_UNPARSEABLE', '周网格中有无法识别的课程条目', rowIndex);
          continue;
        }
        parsed.day = column;
        parsed.first = rowIndex;
        parsed.last = lastRow;
        meetings.push(parsed);
      }
      column += colSpan;
    }
  }
  evidence.gridEntries = meetings.length;
  if (meetings.length === 0) issue('error', 'GRID_EMPTY', '周网格没有课程条目');

  var detail = detailTable();
  if (!detail) {
    issue('error', 'DETAIL_MISSING', '未找到课程明细表');
    return { schema: 1, kind: 'timetable', complete: false, term: term, courses: [], meetings: [], issues: issues, evidence: evidence };
  }
  var headerIndex = {};
  detail.header.forEach(function (name, index) { if (name && headerIndex[name] == null) headerIndex[name] = index; });
  var requiredHeaders = ['新课程序号', '课程名称', '必/选修', '修读类别', '考试/查', '学分', '教师', '上课时间', '上课地点', '备注', '校区'];
  requiredHeaders.forEach(function (name) {
    if (headerIndex[name] == null) issue('error', 'DETAIL_HEADER_MISSING', '课程明细缺少列：' + name);
  });
  var detailRows = Array.prototype.slice.call(detail.body.rows);
  evidence.detailRows = detailRows.length;
  var courses = [];
  var weeklyByCode = {};
  var seenCodes = {};
  var weekdayNumbers = { '一': 1, '二': 2, '三': 3, '四': 4, '五': 5, '六': 6, '日': 7 };
  var signature = function (day, first, last, weeks) { return day + ':' + first + '-' + last + ':' + weeks.join(','); };

  detailRows.forEach(function (tr, index) {
    var rowNumber = index + 1;
    var values = Array.prototype.slice.call(tr.cells).map(function (td) { return clean(td.innerText); });
    function field(name) { return headerIndex[name] == null ? '' : (values[headerIndex[name]] || ''); }
    var code = field('新课程序号');
    var name = field('课程名称');
    var timeText = field('上课时间');
    if (!code || !name) {
      issue('error', 'DETAIL_ROW_INVALID', '课程明细缺少课程号或课程名', rowNumber);
      return;
    }
    var pattern = /星期([一二三四五六日])\s+(\d+)-(\d+)节\s*\[([^\]]+)\]/g;
    var schedules = [];
    var match;
    while ((match = pattern.exec(timeText)) !== null) {
      try {
        schedules.push({
          day: weekdayNumbers[match[1]],
          first: parseInt(match[2], 10),
          last: parseInt(match[3], 10),
          weeks: parseWeeks(match[4])
        });
      } catch (error) {
        issue('error', 'DETAIL_WEEKS_INVALID', '课程明细周次无法识别', rowNumber);
      }
    }
    if (schedules.length === 0) {
      evidence.skippedNonWeekly += 1;
      return;
    }
    var removePattern = /星期([一二三四五六日])\s+(\d+)-(\d+)节\s*\[([^\]]+)\]/g;
    var remainder = timeText.replace(removePattern, '').replace(/[\s,，]+/g, '');
    if (remainder) issue('error', 'DETAIL_TIME_UNPARSEABLE', '课程明细的周次安排无法完整识别', rowNumber);
    if (seenCodes[code]) {
      issue('error', 'DETAIL_DUPLICATE', '课程明细出现重复课程号', rowNumber);
      return;
    }
    seenCodes[code] = true;
    var creditText = field('学分');
    var credit = creditText === '' ? null : Number(creditText);
    if (credit != null && !isFinite(credit)) credit = null;
    weeklyByCode[code] = {
      code: code,
      name: name,
      teachers: field('教师'),
      requirement: field('必/选修'),
      studyType: field('修读类别'),
      assessment: field('考试/查'),
      credits: credit,
      note: field('备注'),
      campus: field('校区')
    };
    courses.push(weeklyByCode[code]);
  });
  evidence.weeklyDetailRows = courses.length;

  var gridByCode = {};
  meetings.forEach(function (meeting) {
    var course = weeklyByCode[meeting.courseCode];
    if (!course) {
      issue('error', 'GRID_UNKNOWN_COURSE', '周网格课程未出现在课程明细中', meeting.day);
      return;
    }
    if (course.name !== meeting.courseName) {
      issue('error', 'GRID_NAME_MISMATCH', '周网格课程名与课程明细不一致', meeting.day);
      return;
    }
    if (!gridByCode[meeting.courseCode]) gridByCode[meeting.courseCode] = [];
    gridByCode[meeting.courseCode].push(signature(meeting.day, meeting.first, meeting.last, meeting.weeks));
  });
  courses.forEach(function (course) {
    var expected = [];
    var row = detailRows.find(function (tr) {
      var codeCell = tr.cells[headerIndex['新课程序号']];
      return codeCell && clean(codeCell.innerText) === course.code;
    });
    if (row) {
      var timeText = clean(row.cells[headerIndex['上课时间']].innerText);
      var pattern = /星期([一二三四五六日])\s+(\d+)-(\d+)节\s*\[([^\]]+)\]/g;
      var match;
      while ((match = pattern.exec(timeText)) !== null) {
        try {
          expected.push(signature(weekdayNumbers[match[1]], parseInt(match[2], 10), parseInt(match[3], 10), parseWeeks(match[4])));
        } catch (error) { /* already reported */ }
      }
    }
    var actual = gridByCode[course.code] || [];
    expected.sort();
    actual.sort();
    if (expected.join('|') !== actual.join('|')) {
      issue('error', 'GRID_DETAIL_MISMATCH', '周网格与课程明细的周次安排不一致');
    }
  });
  Object.keys(gridByCode).forEach(function (code) {
    if (!weeklyByCode[code]) issue('error', 'GRID_COURSE_NOT_WEEKLY', '周网格出现了非周次课程');
  });

  var hasError = issues.some(function (item) { return item.severity === 'error'; });
  var complete = !hasError && term !== '' && courses.length > 0 && meetings.length > 0;
  if (!complete && !hasError) issue('error', 'INCOMPLETE_DATA', '课表数据不完整');
  return {
    schema: 1,
    kind: 'timetable',
    complete: complete,
    term: term,
    courses: courses,
    meetings: meetings,
    issues: issues,
    evidence: evidence
  };
})()
