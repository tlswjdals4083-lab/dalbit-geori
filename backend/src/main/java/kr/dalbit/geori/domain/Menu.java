package kr.dalbit.geori.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "menu_item")
public class Menu {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
  public Long id;
  public Long storeId;
  public String name;
  public String description;
  public int price;
  /** 대표 메뉴 */
  public boolean signature;
  public String photoUrl;
  public int sortOrder;
}
