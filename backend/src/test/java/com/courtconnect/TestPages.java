package com.courtconnect;
import com.fasterxml.jackson.databind.JsonNode;

/** Test helper: list endpoints answer one page ({ items, page, size, total_items, total_pages }); most tests only need the rows. */
final class TestPages {
  private TestPages(){}
  static JsonNode items(JsonNode n){ return n != null && n.isObject() && n.has("items") && n.has("total_items") ? n.get("items") : n; }
}
