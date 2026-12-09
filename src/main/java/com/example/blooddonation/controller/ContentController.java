package com.example.blooddonation.controller;
import com.example.blooddonation.dto.ContentDtos.*;
import com.example.blooddonation.service.ContentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController @RequestMapping("/api/contents") @RequiredArgsConstructor
public class ContentController {
    private final ContentService service;
    @GetMapping public List<FeedItem> feed(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return service.feed(actor(jwt),page,size);
    }
    @GetMapping("/{id}") public PublicContent detail(@AuthenticationPrincipal Jwt jwt,@PathVariable Integer id) {return service.detail(actor(jwt),id);}
    @GetMapping("/manage") public List<ManagedContent> managed(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return service.managed(actor(jwt),page,size);
    }
    @GetMapping("/manage/{id}") public ManagedContent managedDetail(@AuthenticationPrincipal Jwt jwt,@PathVariable Integer id) {return service.managedDetail(actor(jwt),id);}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public ManagedContent create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody WriteContent in) {return service.create(actor(jwt),in);}
    @PutMapping("/{id}") public ManagedContent update(@AuthenticationPrincipal Jwt jwt,@PathVariable Integer id,@Valid @RequestBody WriteContent in) {return service.update(actor(jwt),id,in);}
    @PatchMapping("/{id}/publish") public ManagedContent publish(@AuthenticationPrincipal Jwt jwt,@PathVariable Integer id) {return service.publish(actor(jwt),id);}
    @PatchMapping("/{id}/hide") public ManagedContent hide(@AuthenticationPrincipal Jwt jwt,@PathVariable Integer id) {return service.hide(actor(jwt),id);}
    static Integer actor(Jwt jwt) {
        try {
            String s=jwt==null?null:jwt.getSubject(); int id=Integer.parseInt(s);
            if(id<=0 || !Integer.toString(id).equals(s)) throw new NumberFormatException(); return id;
        } catch(NumberFormatException e) {throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Token không hợp lệ");}
    }
}