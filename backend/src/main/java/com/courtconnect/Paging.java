package com.courtconnect;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import java.util.List;
import java.util.function.Function;

/**
 * Pagination for lists that grow over time (bookings, booking records, payments, notifications).
 * ?page= is 0-based (default 0); ?size= is 1 – MAX_SIZE (default DEFAULT_SIZE). Anything else answers 400.
 */
public final class Paging {
  public static final int DEFAULT_SIZE = 20, MAX_SIZE = 100;
  private Paging(){}

  /** One page: the rows, where we are, and how many there are in total. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public record PageDto<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
    static <E, T> PageDto<T> of(Page<E> p, Function<E, T> map){
      return new PageDto<>(p.getContent().stream().map(map).toList(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }
    /** For lists filtered in memory (booking records): slices the already-filtered rows. */
    static <T> PageDto<T> slice(List<T> all, PageRequest r){
      int from = (int) Math.min(all.size(), r.getOffset()), to = Math.min(all.size(), from + r.getPageSize());
      return new PageDto<>(all.subList(from, to), r.getPageNumber(), r.getPageSize(), all.size(), (all.size() + r.getPageSize() - 1) / r.getPageSize());
    }
  }

  public static PageRequest request(Integer page, Integer size, Sort sort){
    int p = page == null ? 0 : page, s = size == null ? DEFAULT_SIZE : size;
    if (p < 0) throw new ApiException(HttpStatus.BAD_REQUEST, "page", "page must be 0 or more.");
    if (s < 1 || s > MAX_SIZE) throw new ApiException(HttpStatus.BAD_REQUEST, "size", "size must be 1 to " + MAX_SIZE + ".");
    return PageRequest.of(p, s, sort);
  }
}
