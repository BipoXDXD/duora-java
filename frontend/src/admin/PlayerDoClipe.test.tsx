import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { PlayerDoClipe } from "./PlayerDoClipe";

describe("PlayerDoClipe", () => {
  it("playerMostraDuracaoEmTextoESrcCorreto", () => {
    const { container } = render(<PlayerDoClipe denunciaId="den-55" duracaoMs={2000} />);

    expect(screen.getByText("Duração do áudio: 2 s")).toBeInTheDocument();
    const audio = container.querySelector("audio");
    expect(audio).not.toBeNull();
    expect(audio).toHaveAttribute("controls");
    expect(audio).toHaveAttribute("src", "/api/admin/denuncias/den-55/clipe");
  });
});
