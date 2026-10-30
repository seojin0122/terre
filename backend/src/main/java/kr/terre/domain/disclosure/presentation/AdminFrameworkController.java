package kr.terre.domain.disclosure.presentation;

import jakarta.validation.Valid;
import kr.terre.domain.disclosure.application.AdminFrameworkService;
import kr.terre.domain.disclosure.model.Framework;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 공시 기준 등록 · 수정. 서비스에 위임만 하고 권한 · 업무 규칙은 서비스(AOP 포함)가 맡는다. */
@RestController
@RequestMapping("/api/v1/admin/frameworks")
@RequiredArgsConstructor
public class AdminFrameworkController {

	// 관리자 공시 기준 유스케이스.
	private final AdminFrameworkService adminFrameworkService;

	/** 등록. 201 과 등록된 공시 기준을 돌려준다. */
	@PostMapping
	public ResponseEntity<AdminFrameworkResponse> register(@Valid @RequestBody AdminFrameworkRequest request) {
		// 1) 요청을 도메인 객체로 바꿔 서비스에 맡기고, 결과를 응답으로 바꾼다 (이미 있는 코드면 서비스가 409)
		Framework saved = adminFrameworkService.register(request.toFramework());
		// 2) 새로 만들었으므로 201 Created 로 답한다
		return ResponseEntity.status(HttpStatus.CREATED).body(AdminFrameworkResponse.from(saved));
	}

	/** 수정. 200 과 수정된 공시 기준을 돌려준다. */
	@PutMapping("/{code}")
	public ResponseEntity<AdminFrameworkResponse> update(@PathVariable("code") String code,
			@Valid @RequestBody AdminFrameworkUpdateRequest request) {
		// 1) 경로의 code 와 요청 값을 합쳐 서비스에 맡기고, 결과를 응답으로 바꾼다 (없는 코드면 서비스가 404)
		Framework saved = adminFrameworkService.update(request.toFramework(code));
		// 2) 200 OK 로 답한다
		return ResponseEntity.ok(AdminFrameworkResponse.from(saved));
	}
}
