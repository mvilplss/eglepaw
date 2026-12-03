package com.eglepaw.back.controller;

import com.eglepaw.back.common.Result;
import com.eglepaw.back.dto.DeviceItem;
import com.eglepaw.back.dto.PageResult;
import com.eglepaw.back.dto.RpcRequest;
import com.eglepaw.back.service.DeviceService;
import com.eglepaw.back.service.RpcService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/devices")
public class DeviceController {

    private final DeviceService deviceService;
    private final RpcService rpcService;

    public DeviceController(DeviceService deviceService, RpcService rpcService) {
        this.deviceService = deviceService;
        this.rpcService = rpcService;
    }

    @GetMapping
    public Result<PageResult<DeviceItem>> page(@RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "10") long pageSize,
                                               @RequestParam(required = false) String keyword) {
        return Result.ok(deviceService.page(page, pageSize, keyword));
    }

    @GetMapping("/{id}")
    public Result<DeviceItem> detail(@PathVariable long id) {
        return Result.ok(deviceService.detail(id));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable long id) {
        deviceService.delete(id);
        return Result.ok();
    }

    /**
     * 管理端向在线设备下发 JSON-RPC 命令(接口调试), 响应原样透传。
     */
    @PostMapping("/rpc")
    public Result<Object> rpc(@Valid @RequestBody RpcRequest request) {
        Object response = rpcService.dispatch(request.deviceId(), request.method(), request.params());
        return Result.ok(response);
    }
}
