package ru.interview.trainer.review;

import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import ru.interview.trainer.review.ReviewService.CatalogTarget;

@Controller
@RequestMapping("/reviews/{target}/{id}")
class ReviewController {
    private final ReviewService reviews;

    ReviewController(ReviewService reviews) { this.reviews = reviews; }

    @GetMapping
    String page(@PathVariable CatalogTarget target, @PathVariable long id, Principal principal, Model model) {
        model.addAttribute("ownReviews",reviews.own(principal.getName(),target,id));
        model.addAttribute("target",target);
        model.addAttribute("targetId",id);
        return "analytics/reviews";
    }

    @PostMapping
    String add(@PathVariable CatalogTarget target, @PathVariable long id, @RequestParam String comment,
               @RequestParam int rate, Principal principal) {
        reviews.add(principal.getName(),target,id,comment,rate);
        return redirect(target,id);
    }

    @PostMapping("/{review}/edit")
    String edit(@PathVariable CatalogTarget target, @PathVariable long id, @PathVariable long review,
                @RequestParam String comment, @RequestParam int rate, Principal principal) {
        reviews.edit(principal.getName(),target,id,review,comment,rate);
        return redirect(target,id);
    }

    @PostMapping("/{review}/delete")
    String delete(@PathVariable CatalogTarget target, @PathVariable long id, @PathVariable long review,
                  Principal principal) {
        reviews.delete(principal.getName(),target,id,review);
        return redirect(target,id);
    }

    private static String redirect(CatalogTarget target, long id) {
        return "redirect:/reviews/" + target.name() + "/" + id;
    }
}
