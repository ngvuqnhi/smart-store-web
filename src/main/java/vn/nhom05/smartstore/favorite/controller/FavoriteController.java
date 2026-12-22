package vn.nhom05.smartstore.favorite.controller;

import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.favorite.dto.Favorite;
import vn.nhom05.smartstore.favorite.dto.FavoriteIds;
import vn.nhom05.smartstore.favorite.dto.FavoriteState;
import vn.nhom05.smartstore.favorite.service.FavoriteService;
import vn.nhom05.smartstore.user.service.AccountService;

@RestController
@RequestMapping("/api/v1/favorites")
public class FavoriteController {
    private final FavoriteService favorites;
    private final AccountService accounts;

    public FavoriteController(FavoriteService favorites, AccountService accounts) {
        this.favorites = favorites;
        this.accounts = accounts;
    }

    @GetMapping
    public List<Favorite> list() {
        return favorites.list(accounts.currentId());
    }

    @GetMapping("/ids")
    public List<String> ids() {
        return favorites.ids(accounts.currentId());
    }

    @GetMapping("/state")
    public FavoriteIds state() {
        return favorites.state(accounts.currentId());
    }

    @PutMapping("/{productId}")
    public FavoriteState add(@PathVariable String productId) {
        return favorites.add(accounts.currentId(), productId);
    }

    @DeleteMapping("/{productId}")
    public FavoriteState remove(@PathVariable String productId) {
        return favorites.remove(accounts.currentId(), productId);
    }
}
