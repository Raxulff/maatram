package org.maatram.controller;

import org.maatram.service.CourseCatalog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Lists used by the sign-up form before anyone is logged in. */
@RestController
public class CatalogController {
    /** [{degree, years, branches:[...]}] for the common Tamil Nadu courses. */
    @GetMapping("/api/catalog/courses")
    public List<CourseCatalog.Course> courses() { return CourseCatalog.ALL; }
}
