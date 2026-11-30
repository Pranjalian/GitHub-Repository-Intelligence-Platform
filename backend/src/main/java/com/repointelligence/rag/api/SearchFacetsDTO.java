package com.repointelligence.rag.api;

import java.util.List;

/**
 * What a snapshot's search index contains, so the filters can offer real choices instead of free text. Empty
 * lists with {@code indexed=false} when the snapshot has no stored chunks yet. Each list is ordered by chunk
 * count, largest first, and capped.
 */
public record SearchFacetsDTO(boolean indexed, List<Facet> languages, List<Facet> modules, List<Facet> fileTypes) {

	/** One filter value and how many chunks carry it. */
	public record Facet(String value, long count) {
	}

}
