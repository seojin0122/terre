-- 기존 사후환경영향조사 요약표(survey_summary, V28)를 리뉴얼 요약표로 옮길 때 내용을 자르거나 실패하지 않도록
-- 칸 폭을 기존 표와 같게 넓힌다. 폭을 넓히는 것만 하므로 기존 행은 바뀌지 않는다.
ALTER TABLE rnw_material_survey_row
    ALTER COLUMN item TYPE VARCHAR(300),
    ALTER COLUMN period TYPE VARCHAR(300),
    ALTER COLUMN baseline_value TYPE VARCHAR(2000),
    ALTER COLUMN current_value TYPE VARCHAR(2000),
    ALTER COLUMN unit TYPE VARCHAR(100),
    ALTER COLUMN criterion TYPE VARCHAR(2000);
