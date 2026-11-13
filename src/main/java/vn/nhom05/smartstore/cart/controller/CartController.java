package vn.nhom05.smartstore.cart.controller;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.cart.dto.Cart;
import vn.nhom05.smartstore.cart.dto.QuantityRequest;
import vn.nhom05.smartstore.cart.service.CartService;
import vn.nhom05.smartstore.user.service.AccountService;

@RestController
@RequestMapping("/api/v1/cart")
public class CartController {
    private final CartService carts;
    private final AccountService accounts;

    public CartController(CartService carts, AccountService accounts) {
        this.carts = carts;
        this.accounts = accounts;
    }

    @GetMapping
    public Cart get() {
        return carts.get(accounts.currentId());
    }

    @PutMapping("/items/{offerId}")
    public Cart setQuantity(@PathVariable String offerId, @Valid @RequestBody QuantityRequest body) {
        return carts.setQuantity(accounts.currentId(), offerId, body.quantity());
    }

    @DeleteMapping("/items/{offerId}")
    public Cart remove(@PathVariable String offerId) {
        return carts.remove(accounts.currentId(), offerId);
    }
}
