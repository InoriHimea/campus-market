package com.campus.market;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.market.config.AppProperties;
import com.campus.market.config.DataSeeder;
import com.campus.market.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/** 开启演示数据时口令必须显式提供，不能用空口令建出可登录的管理员。 */
class StartupSecretsTest {
    @Test
    @DisplayName("开启演示数据但未给口令：启动失败，且不会建任何账号")
    void seedWithoutPasswordsFailsStartup() {
        AppProperties props = new AppProperties();
        props.getSeed().setEnabled(true);
        props.getSeed().setAdminPassword("set");
        props.getSeed().setUserPassword(" ");
        UserRepository users = Mockito.mock(UserRepository.class);
        Mockito.when(users.count()).thenReturn(0L);
        DataSeeder seeder = new DataSeeder(props, users, null, null, null, null, null, null, null, null, null, null, null);

        assertThatThrownBy(() -> seeder.run(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SEED_USER_PASSWORD");
        Mockito.verify(users, Mockito.never()).save(Mockito.any());
    }
}
