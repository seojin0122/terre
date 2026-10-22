package kr.terre.domain.reference.application;

import java.io.InputStream;
import kr.terre.domain.reference.model.CompanyWorkbookReader;
import kr.terre.domain.reference.model.CompanyWorkbookValidator;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ValidateCompanyWorkbookService {
    private final CompanyWorkbookReader reader;

    public WorkbookValidationResult validate(InputStream input) {
        return CompanyWorkbookValidator.validate(reader.read(input));
    }
}
