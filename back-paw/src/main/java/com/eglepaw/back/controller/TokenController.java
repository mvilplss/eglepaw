package com.eglepaw.back.controller;

import com.eglepaw.back.common.Result;
import com.eglepaw.back.dto.PageResult;
import com.eglepaw.back.dto.TokenCreated;
import com.eglepaw.back.dto.TokenCreateRequest;
import com.eglepaw.back.dto.TokenItem;
import com.eglepaw.back.service.TokenService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/tokens")
public class TokenController {

    private final TokenService tokenService;

    public TokenController(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @PostMapping
    public Result<TokenCreated> create(@Valid @RequestBody TokenCreateRequest request) {
        return Result.ok(tokenService.create(request.name()));
    }

    @GetMapping
    public Result<PageResult<TokenItem>> page(@RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "10") long pageSize,
                                               @RequestParam(required = false) Integer status) {
        return Result.ok(tokenService.page(page, pageSize, status));
    }

    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable long id, @RequestBody Map<String, Integer> body) {
        Integer status = body.get("status");
        if (status == null) {
            return Result.error(400, "status不能为空");
        }
        tokenService.updateStatus(id, status);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable long id) {
        tokenService.delete(id);
        return Result.ok();
    }
}
