#include "ui/theme.hpp"

namespace ml::ui::theme {

Palette now = kDark;
bool isLight = false;

void use(bool light)
{
    isLight = light;
    now = light ? kLight : kDark;
}

}  // namespace ml::ui::theme
