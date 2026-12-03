package com.roadflow.rfi;

import java.util.List;

/** The partly approved revision and the new drafts for the rejected stretches. */
public record PartialResult(RevisionView decided, List<RevisionView> newRevisions) {}
