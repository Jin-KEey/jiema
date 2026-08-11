package com.apistation.identity.internal.application;

import java.util.List;

public record IdentityImportResult(int imported, int skipped, int invalid, List<IdentityImportError> errors) { }
