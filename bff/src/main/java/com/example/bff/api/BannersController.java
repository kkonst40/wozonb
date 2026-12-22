package com.example.bff.api;

import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.application.MediaFacade;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class BannersController {

    private final MediaFacade mediaFacade;

    public BannersController(MediaFacade mediaFacade) {
        this.mediaFacade = mediaFacade;
    }

    @GetMapping("/api/banners")
    public List<MediaImageDto> list() {
        return mediaFacade.banners();
    }
}
