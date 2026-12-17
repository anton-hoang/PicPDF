package com.example.picpdf;

import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;

import com.example.picpdf.databinding.ActivityMainBinding;

/**
 * Activity chính duy nhất (Single-Activity Architecture) của ứng dụng PicPDF.
 * Chịu trách nhiệm thiết lập Toolbar, Edge-to-Edge và điều phối Navigation Component.
 */
public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private NavController navController;
    private AppBarConfiguration appBarConfiguration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Bật hiển thị tràn viền (Edge-to-Edge) tương thích từ API 24 trở lên
        EdgeToEdge.enable(this);

        // Khởi tạo ViewBinding thay cho setContentView(R.layout.activity_main)
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Tự động căn lề tránh thanh trạng thái, thanh điều hướng và bàn phím ảo (IME) khi bật Edge-to-Edge
        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime()
            );
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        setupNavigation();
    }

    /**
     * Thiết lập MaterialToolbar gắn với NavController.
     * Lưu ý: Khi dùng FragmentContainerView, phải lấy NavHostFragment qua SupportFragmentManager
     * thay vì Navigation.findNavController() trực tiếp trong onCreate().
     */
    private void setupNavigation() {
        setSupportActionBar(binding.toolbar);

        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);

        if (navHostFragment != null) {
            navController = navHostFragment.getNavController();

            // Khai báo HomeFragment là màn hình gốc (không hiện nút Back trên Toolbar)
            appBarConfiguration = new AppBarConfiguration.Builder(R.id.homeFragment).build();

            // Tự động cập nhật tiêu đề Toolbar và nút Back khi chuyển đổi giữa các Fragment
            NavigationUI.setupActionBarWithNavController(this, navController, appBarConfiguration);
        }
    }

    /**
     * Xử lý sự kiện khi người dùng nhấn nút mũi tên quay lại (Up button) trên Toolbar.
     */
    @Override
    public boolean onSupportNavigateUp() {
        if (navController != null && appBarConfiguration != null) {
            return NavigationUI.navigateUp(navController, appBarConfiguration)
                    || super.onSupportNavigateUp();
        }
        return super.onSupportNavigateUp();
    }
}
