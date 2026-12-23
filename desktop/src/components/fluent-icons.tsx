import airplane from '@fluentui/svg-icons/icons/airplane_20_filled.svg?raw'
import arrowLeft from '@fluentui/svg-icons/icons/arrow_left_20_filled.svg?raw'
import arrowSync from '@fluentui/svg-icons/icons/arrow_sync_20_filled.svg?raw'
import bars from '@fluentui/svg-icons/icons/data_bar_vertical_20_filled.svg?raw'
import desktop from '@fluentui/svg-icons/icons/desktop_20_filled.svg?raw'
import home from '@fluentui/svg-icons/icons/home_20_filled.svg?raw'
import list from '@fluentui/svg-icons/icons/text_bullet_list_ltr_20_filled.svg?raw'
import moon from '@fluentui/svg-icons/icons/weather_moon_20_filled.svg?raw'
import panel from '@fluentui/svg-icons/icons/panel_left_20_filled.svg?raw'
import people from '@fluentui/svg-icons/icons/people_20_filled.svg?raw'
import pie from '@fluentui/svg-icons/icons/data_pie_20_filled.svg?raw'
import savings from '@fluentui/svg-icons/icons/savings_20_filled.svg?raw'
import search from '@fluentui/svg-icons/icons/search_16_filled.svg?raw'
import settings from '@fluentui/svg-icons/icons/settings_20_filled.svg?raw'
import shapes from '@fluentui/svg-icons/icons/shapes_20_filled.svg?raw'
import sun from '@fluentui/svg-icons/icons/weather_sunny_20_filled.svg?raw'
import tag from '@fluentui/svg-icons/icons/tag_20_filled.svg?raw'
import wallet from '@fluentui/svg-icons/icons/wallet_20_filled.svg?raw'

// Windows' own icons, filled, for the menu and the title bar. They are drawn for 20 pixels, and `Search` for 16: at any other size their edges blur.
const icon = (svg: string) => () => <span aria-hidden className="contents [&_path]:fill-current" dangerouslySetInnerHTML={{ __html: svg }} />

export const Airplane = icon(airplane)
export const ArrowLeft = icon(arrowLeft)
export const ArrowSync = icon(arrowSync)
export const Bars = icon(bars)
export const Desktop = icon(desktop)
export const Home = icon(home)
export const List = icon(list)
export const Moon = icon(moon)
export const Panel = icon(panel)
export const People = icon(people)
export const Pie = icon(pie)
export const Savings = icon(savings)
export const Search = icon(search)
export const Settings = icon(settings)
export const Shapes = icon(shapes)
export const Sun = icon(sun)
export const Tag = icon(tag)
export const Wallet = icon(wallet)
