package vn.nhom05.smartstore.favorite.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import vn.nhom05.smartstore.favorite.service.FavoriteService;
import vn.nhom05.smartstore.user.service.AccountService;

@Controller
public class FavoritePageController {
    private final FavoriteService favorites;
    private final AccountService accounts;

    public FavoritePageController(FavoriteService favorites, AccountService accounts) {
        this.favorites = favorites;
        this.accounts = accounts;
    }

    @GetMapping("/favorites")
    String favorites(@RequestParam(defaultValue = "recent") String sort, Model model) {
        model.addAttribute("favorites", favorites.list(accounts.currentId(), sort));
        model.addAttribute("sort", sort);
        model.addAttribute("pageTitle", "Sản phẩm yêu thích");
        model.addAttribute("activePage", "favorites");
        return "user/favorites";
    }
}
