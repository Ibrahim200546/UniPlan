package kz.uniplan.app.ui.schedule;

import java.net.URI;
import java.net.URISyntaxException;

final class SchedulePortalPolicy {
    static final String HOST = "student.zhetysu.edu.kz";
    static final int PORT = 8059;
    static final String LOGIN = "https://" + HOST + ":" + PORT + "/login";

    private SchedulePortalPolicy() { }

    private static URI httpsUri(String address) {
        if (address == null || address.isEmpty() || address.length() > 2048) return null;
        try {
            URI uri = new URI(address);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getPort() <= 65535 ? uri : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean canOpenExternally(String address) { return httpsUri(address) != null; }

    static boolean isPortal(String address) {
        URI uri = httpsUri(address);
        return uri != null && HOST.equalsIgnoreCase(uri.getHost()) && uri.getPort() == PORT;
    }

    // Runs only on the trusted origin after the user presses the capture button.
    // Rebuild text-only tables from visible rows and recognized columns. Do not copy
    // links, unknown columns, forms, page HTML, scripts, cookies or input values.
    static final String CAPTURE = """
        (() => {
          if (location.protocol !== 'https:' || location.hostname !== 'student.zhetysu.edu.kz'
              || location.port !== '8059') return '';
          const key = text => text.normalize('NFKC').toLowerCase().replace(/[^\\p{L}]/gu, '');
          const groups = [
            ['день','деньнедели','күн','аптакүні','day'],
            ['время','уақыт','уақыты','time'],
            ['наименованиедисциплины','дисциплина','предмет','пән','пәнатауы','subject','course'],
            ['занятие','пара','сабақ','сабақнөмірі','lesson'],
            ['видзанятия','сабақтүрі','type'],
            ['фиопреподавателя','преподаватель','оқытушы','оқытушыныңатыжөні','teacher'],
            ['аудитория','бөлме','кабинет','room']
          ];
          const field = cell => groups.findIndex(group => group.includes(key(cell.innerText)));
          const visible = element => element.getClientRects().length > 0 &&
            getComputedStyle(element).visibility === 'visible' &&
            !element.closest('[hidden],[aria-hidden="true"]');
          let html = '', totalRows = 0, totalChars = 0;
          for (const table of document.querySelectorAll('table')) {
            const form = table.closest('form');
            if (!visible(table) || (form && form.querySelector('input[type="password"]'))) continue;
            const rows = Array.from(table.rows).filter(visible);
            const header = rows.findIndex(row => {
              const fields = Array.from(row.cells).filter(visible).map(field);
              return fields.includes(0) && fields.includes(1) && fields.includes(2);
            });
            if (header < 0) continue;
            const columns = Array.from(rows[header].cells)
              .filter(visible).flatMap(cell => Array(cell.colSpan).fill(field(cell) >= 0));
            if (columns.length > 32) return 'LIMIT';
            const output = document.createElement('table');
            const spans = Array(columns.length).fill(0);
            for (const row of rows.slice(header)) {
              if (++totalRows > 500) return 'LIMIT';
              const result = output.insertRow();
              let column = 0;
              const nextSpans = spans.map(count => Math.max(0, count - 1));
              for (const cell of row.cells) {
                if (!visible(cell)) continue;
                while (column < columns.length && spans[column] > 0) column++;
                const width = cell.colSpan, height = cell.rowSpan || 1;
                if (column + width > columns.length || height > 500) return 'FORMAT';
                const value = result.insertCell();
                value.colSpan = width;
                value.rowSpan = height;
                if (columns.slice(column, column + width).every(Boolean) &&
                    !cell.querySelector('input, textarea, select, iframe, table, [contenteditable]')) {
                  const safeText = cell.innerText.trim();
                  totalChars += safeText.length;
                  if (safeText.length > 2048 || totalChars > 120000) return 'LIMIT';
                  safeText.split(/\\r?\\n/).forEach((line, i) => {
                    if (i) value.append(document.createElement('br'));
                    value.append(document.createTextNode(line));
                  });
                }
                for (let n = 0; n < width; n++) nextSpans[column++] = height - 1;
              }
              spans.splice(0, spans.length, ...nextSpans);
            }
            html += output.outerHTML;
            if (html.length > 150000) return 'LIMIT';
          }
          return html;
        })();
        """;
}
