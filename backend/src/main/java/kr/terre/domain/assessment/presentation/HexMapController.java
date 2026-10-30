package kr.terre.domain.assessment.presentation;

import java.util.List;
import kr.terre.domain.assessment.application.HexMapService;
import kr.terre.domain.assessment.model.HexCell;
import kr.terre.domain.assessment.model.HexInputException;
import kr.terre.global.exception.ErrorResponse;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 지도 입력을 도메인 값으로 바꾸고 업무 결과만 JSON으로 변환한다. */
@RestController
@RequestMapping("/api/v1/sites/{id}/hex")
@RequiredArgsConstructor
public class HexMapController {
    private final HexMapService service;
    public record Cell(String id,List<List<Double>> ring) {}
    public record Request(List<Cell> cells) {}

    @GetMapping
    public HexMapResponse.Params params(@CurrentActor Actor actor,@PathVariable("id") long id) {
        return HexMapResponse.Params.from(service.params(actor,id));
    }
    @PostMapping
    public HexMapResponse.Result evaluate(@CurrentActor Actor actor,@PathVariable("id") long id,@RequestBody Request request) {
        if(request==null || request.cells()==null || request.cells().isEmpty() || request.cells().size()>HexMapService.MAX_CELLS)
            throw new HexInputException("칸 수가 너무 많거나 없습니다(최대 3000칸)");
        var cells=request.cells().stream().map(c->{
            if(c==null) throw new HexInputException("비어 있는 칸이 있습니다");
            return HexCell.from(c.id(),c.ring());
        }).toList();
        return HexMapResponse.Result.from(service.evaluate(actor,id,cells));
    }
    @ExceptionHandler(HexInputException.class)
    public ResponseEntity<ErrorResponse> invalid(HexInputException ex) {
        return ResponseEntity.badRequest().body(ErrorResponse.of(ErrorCode.INVALID_REQUEST,ex.getMessage()));
    }
}
