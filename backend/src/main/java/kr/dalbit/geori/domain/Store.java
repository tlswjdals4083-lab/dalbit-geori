package kr.dalbit.geori.domain;

import jakarta.persistence.*;
import java.time.*;

@Entity
@Table(name = "store")
public class Store {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;

  public String name;
  public String category;
  public String intro;
  public double lat;
  public double lng;
  public int tableCount;
  public int lastOrderMin;
  public String benefitText;
  public boolean benefitHidden;
  public String benefitHiddenReason;
  public boolean active = true;
  public Long stationId;
  public String exitName;
  public int walkMin;
  public String qrCode;
  public String consentVersion;
  public String contactPhone;
  /** 1인당 평균 금액(원). 상인이 알려 준 값. */
  public int avgPrice;
  /** 가게 인증: none(아직 안 냄) | pending(구청 확인 대기) | verified | rejected. verified가 아니면 손님에게 안 보인다. */
  public String verifyStatus = "none";
  public String bizRegNo;
  public String ownerName;
  public String openDate;
  public String verifyNote;
  /** 사업장 주소(인증 때 받음) */
  public String address;
  /** 인허가 대조 결과: match | name_only | address_only | none | loading | unavailable */
  public String licenseStatus;
  public String licenseMessage;
  /** 서울시 착한가격업소 지정 여부(자료 대조) */
  public boolean goodPrice;
  /** 사장님 시험가게의 시연 자리: venue(어느 행사든 행사장 앞), home(어느 집 방향이든 내리는 역). 보통 가게는 null */
  public String demoPlace;
  /** 대표 사진 주소들(쉼표로 구분). 없으면 화면이 업종 그림을 보여 준다. */
  @Column(length = 2000)
  public String photoUrls;
  /** 손님 취향 키워드(쉼표로 구분, MerchantApi.KEYWORDS 중에서). null이면 아직 안 고름, 빈 문자열이면 고르지 않기로 함 */
  public String keywords;
  /** 행사마다 앱에서 미리 예약 받을 팀 수. null이나 0이면 미리 예약은 안 받고 당일 자리 맡기만 */
  public Integer preBookTeams;
  /** 미리 예약 받는 시간대(서비스일 기준 분, 25:00 = 1500). null이면 행사 끝난 뒤부터 / 라스트오더 30분 전까지 */
  public Integer preBookFrom;
  public Integer preBookUntil;
}
