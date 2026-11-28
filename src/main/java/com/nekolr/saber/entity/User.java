package com.nekolr.saber.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.io.Serializable;

/**
 * User Entity
 *
 * @author nekolr
 */
@Getter
@Setter
@ToString
@Entity
@Table(name = "account")
public class User implements Serializable {

    /**
     * 用户 ID
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 用户名
     */
    @NotBlank
    @Column(unique = true)
    private String username;

    /**
     * 密码（BCrypt 哈希）
     */
    @NotBlank
    @ToString.Exclude
    private String password;

    /**
     * 邮箱
     */
    @Column(unique = true)
    private String email;
}
