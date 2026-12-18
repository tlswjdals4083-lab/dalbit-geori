package kr.dalbit.geori.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 모든 리포지토리를 한 파일에 모아 둔다 (considerNestedRepositories = true). */
public final class Repos {
  private Repos() {}

  public interface EventRepo extends JpaRepository<Event, Long> {
    Optional<Event> findFirstByOrderByIdAsc();
  }

  public interface StationRepo extends JpaRepository<Station, Long> {}

  public interface SettingRepo extends JpaRepository<Setting, String> {}

  public interface PhotoRepo extends JpaRepository<Photo, Long> {
    long countByStoreId(Long storeId);
  }

  public interface PushSubRepo extends JpaRepository<PushSub, Long> {
    Optional<PushSub> findFirstByEventIdAndDeviceId(Long eventId, String deviceId);

    List<PushSub> findByEventIdAndEndNotifiedFalse(Long eventId);

    List<PushSub> findByEventId(Long eventId);

    void deleteByDeviceId(String deviceId);

    List<PushSub> findByStoreId(Long storeId);

    Optional<PushSub> findFirstByStoreIdAndEndpoint(Long storeId, String endpoint);

    List<PushSub> findByTasteIsNotNull();

    Optional<PushSub> findFirstByDeviceIdAndTasteIsNotNull(String deviceId);
  }

  public interface StoreRepo extends JpaRepository<Store, Long> {
    List<Store> findAllByOrderByNameAsc();

    /** 미리 예약 팀 수를 셀 때: 두 명이 동시에 마지막 자리를 예약해도 한 명만 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Store s where s.id = :id")
    Optional<Store> lock(@Param("id") Long id);
  }

  public interface MerchantLinkRepo extends JpaRepository<MerchantLink, Long> {
    Optional<MerchantLink> findByTokenHashAndRevokedAtIsNull(String tokenHash);

    List<MerchantLink> findByTokenHash(String tokenHash);

    List<MerchantLink> findByStoreIdAndRevokedAtIsNull(Long storeId);
  }

  public interface StoreDayRepo extends JpaRepository<StoreDay, Long> {
    Optional<StoreDay> findByEventIdAndStoreId(Long eventId, Long storeId);

    List<StoreDay> findByEventId(Long eventId);

    /** 자리 맡기·방문·대기 수락은 이 행을 잠근 채 처리해서 좌석이 넘치지 않게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from StoreDay d where d.eventId = :eventId and d.storeId = :storeId")
    Optional<StoreDay> lock(@Param("eventId") Long eventId, @Param("storeId") Long storeId);
  }

  public interface HoldRepo extends JpaRepository<Hold, Long> {
    /** 방문 확인: QR이 두 번 잇달아 들어와도 빈 테이블을 한 번만 뺀다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from Hold h where h.id = :id")
    Optional<Hold> lock(@Param("id") Long id);

    Optional<Hold> findFirstByStoreIdAndStatusOrderByIdDesc(Long storeId, String status);

    Optional<Hold> findFirstByStoreIdOrderByIdDesc(Long storeId);

    long countByEventIdAndStoreIdAndStatusAndExpiresAtAfter(
        Long eventId, Long storeId, String status, LocalDateTime now);

    long countByEventIdAndStatus(Long eventId, String status);

    long countByEventIdAndStoreIdAndStatus(Long eventId, Long storeId, String status);

    long countByEventIdAndStoreIdAndStatusAndPreHoldTrueAndExpiresAtAfter(
        Long eventId, Long storeId, String status, LocalDateTime now);

    boolean existsByEventIdAndDeviceIdAndPreHoldTrueAndStatus(Long eventId, String deviceId, String status);

    long countByEventIdAndDeviceIdAndStatus(Long eventId, String deviceId, String status);

    List<Hold> findByEventIdAndStatus(Long eventId, String status);

    /** 방문한 지 오래됐는데 아직 나감 처리가 안 된 손님(자동으로 테이블을 돌려준다) */
    List<Hold> findByEventIdAndStatusAndLeftAtIsNullAndVisitedAtLessThanEqual(Long eventId, String status, LocalDateTime t);

    /** 나감 표시: 아직 안 나간 손님일 때만 1. 메모리에 든 옛 값이 아니라 DB를 보고 정해서 테이블을 두 번 돌려주지 않는다 */
    @Modifying
    @Query("update Hold h set h.leftAt = :at where h.id = :id and h.leftAt is null")
    int markLeft(@Param("id") Long id, @Param("at") LocalDateTime at);

    List<Hold> findByEventId(Long eventId);

    List<Hold> findByEventIdAndStatusAndPreHoldTrueAndConfirmByIsNullAndDepartedAtIsNull(Long eventId, String status);

    boolean existsByEventIdAndDeviceIdAndPreHoldTrueAndStatusAndDepartedAtIsNull(Long eventId, String deviceId, String status);

    List<Hold> findByEventIdAndStatusAndExpiresAtLessThanEqual(
        Long eventId, String status, LocalDateTime now);

    List<Hold> findTop10ByEventIdAndStoreIdAndStatusInOrderByIdDesc(
        Long eventId, Long storeId, Collection<String> statuses);

    Optional<Hold> findFirstByEventIdAndDeviceIdOrderByIdDesc(Long eventId, String deviceId);

    List<Hold> findByEventIdAndStatusAndLastTrainNotifiedFalse(Long eventId, String status);

    void deleteByEventId(Long eventId);

    void deleteByDeviceId(String deviceId);
  }

  public interface QueueRepo extends JpaRepository<QueueEntry, Long> {
    Optional<QueueEntry> findFirstByStoreIdAndStatusInOrderByIdDesc(Long storeId, Collection<String> statuses);

    long countByEventIdAndStoreIdAndStatusAndOfferExpiresAtAfter(
        Long eventId, Long storeId, String status, LocalDateTime now);

    List<QueueEntry> findByEventIdAndStoreIdAndStatusOrderByIdAsc(
        Long eventId, Long storeId, String status);

    List<QueueEntry> findByEventIdAndStatus(Long eventId, String status);

    List<QueueEntry> findByEventIdAndStatusAndOfferExpiresAtLessThanEqual(
        Long eventId, String status, LocalDateTime now);

    Optional<QueueEntry> findFirstByEventIdAndDeviceIdAndStatusInOrderByIdDesc(
        Long eventId, String deviceId, Collection<String> statuses);

    void deleteByEventId(Long eventId);

    void deleteByDeviceId(String deviceId);
  }

  public interface TripRepo extends JpaRepository<Trip, Long> {
    Optional<Trip> findFirstByEventIdAndDeviceIdOrderByIdDesc(Long eventId, String deviceId);

    long countByEventId(Long eventId);

    void deleteByEventId(Long eventId);

    void deleteByDeviceId(String deviceId);
  }

  public interface ConsentRepo extends JpaRepository<Consent, Long> {
    List<Consent> findBySubjectTypeAndSubjectIdOrderByIdAsc(String subjectType, String subjectId);
  }

  public interface ActivityRepo extends JpaRepository<Activity, Long> {
    long countByEventIdAndType(Long eventId, String type);

    long countByEventIdAndStoreIdAndType(Long eventId, Long storeId, String type);

    /** 집 방향을 고른 사람 중 가게 방문이 확인된 기기 수(비율이 100%를 넘지 않게 같은 사람들 안에서 센다) */
    @Query("select count(distinct a.deviceId) from Activity a where a.eventId = :eventId and a.type = 'visit'"
        + " and exists (select 1 from Trip t where t.eventId = a.eventId and t.deviceId = a.deviceId)")
    long visitorsWithTrip(@Param("eventId") Long eventId);

    /** 최근 몇 분 동안 이 가게를 본 다른 기기 수 (노출 상한, R-05). */
    @Query(
        "select count(distinct a.deviceId) from Activity a where a.eventId = :eventId and"
            + " a.storeId = :storeId and a.type = 'exposure' and a.at > :since and a.deviceId <>"
            + " :deviceId")
    long recentViewers(
        @Param("eventId") Long eventId,
        @Param("storeId") Long storeId,
        @Param("since") LocalDateTime since,
        @Param("deviceId") String deviceId);

    boolean existsByEventIdAndStoreIdAndDeviceIdAndTypeAndAtAfter(
        Long eventId, Long storeId, String deviceId, String type, LocalDateTime since);

    void deleteByEventId(Long eventId);

    void deleteByDeviceId(String deviceId);
  }

  public interface AdminUserRepo extends JpaRepository<AdminUser, Long> {
    Optional<AdminUser> findByLoginId(String loginId);
  }

  public interface ActionLogRepo extends JpaRepository<AdminActionLog, Long> {
    List<AdminActionLog> findTop50ByIdLessThanOrderByIdDesc(Long before);
  }

  public interface StationStatRepo extends JpaRepository<StationStat, Long> {
    List<StationStat> findByEventIdOrderByRatioDesc(Long eventId);
  }

  public interface BookingRepo extends JpaRepository<Booking, Long> {
    Optional<Booking> findByEventIdAndStoreIdAndDeviceId(Long eventId, Long storeId, String deviceId);

    List<Booking> findByEventIdAndDeviceIdOrderByBookAtMinAsc(Long eventId, String deviceId);

    List<Booking> findByEventId(Long eventId);

    /** 살아 있는 예약(가게가 취소하지 않은 것) */
    List<Booking> findByEventIdAndStoreIdAndCancelledAtIsNull(Long eventId, Long storeId);

    List<Booking> findByStoreIdOrderByBookAtMinAsc(Long storeId);

    void deleteByDeviceId(String deviceId);
  }

  public interface DayBookingRepo extends JpaRepository<DayBooking, Long> {
    List<DayBooking> findByStoreIdAndBookDateAndCancelledAtIsNull(Long storeId, java.time.LocalDate date);

    Optional<DayBooking> findByStoreIdAndDeviceIdAndBookDate(Long storeId, String deviceId, java.time.LocalDate date);

    List<DayBooking> findByDeviceIdAndBookDate(String deviceId, java.time.LocalDate date);

    List<DayBooking> findByDeviceIdAndBookDateGreaterThanEqualOrderByBookDateAscBookAtMinAsc(String deviceId, java.time.LocalDate from);

    List<DayBooking> findByStoreIdAndBookDateGreaterThanEqualOrderByBookDateAscBookAtMinAsc(Long storeId, java.time.LocalDate from);

    void deleteByDeviceId(String deviceId);
  }

  public interface MenuRepo extends JpaRepository<Menu, Long> {
    List<Menu> findByStoreIdOrderBySortOrderAsc(Long storeId);
  }

  public interface ReviewRepo extends JpaRepository<Review, Long> {
    List<Review> findTop20ByStoreIdOrderByIdDesc(Long storeId);

    long countByStoreId(Long storeId);

    @Query("select coalesce(avg(r.rating), 0) from Review r where r.storeId = :storeId")
    double avgRating(@Param("storeId") Long storeId);

    boolean existsByHoldId(Long holdId);

    void deleteByDeviceId(String deviceId);
  }

  public interface SiteRepo extends JpaRepository<Site, String> {
    List<Site> findByQuarterOrderByNightShareAsc(String quarter);
  }
}
