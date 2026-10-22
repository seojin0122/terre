package kr.terre.domain.reference.model;

/** 원본 값은 보관하지 않고 오류 종류와 엑셀의 1부터 시작하는 위치만 안내한다. 0은 위치를 특정할 수 없다는 뜻이다. */
public record WorkbookValidationError(
        String sheet, int row, int column, String columnName, String code, String message) {

    public String location() {
        if (row == 0) {
            return sheet;
        }
        if (column == 0) {
            return sheet + " " + row + "행 (" + columnName + ")";
        }
        StringBuilder letters = new StringBuilder();
        for (int n = column; n > 0; n = (n - 1) / 26) {
            letters.append((char) ('A' + (n - 1) % 26));
        }
        return sheet + "!" + letters.reverse() + row + (columnName.isEmpty() ? "" : " (" + columnName + ")");
    }
}
