-- This optional fixture has its own Flyway history and runs only in the demo profile.
CREATE FUNCTION pg_temp.add_demo_question(
    p_test bigint, p_topic bigint, p_type text, p_text text, p_difficulty integer,
    p_reference text, p_criteria text, p_options text[], p_correct integer[]
) RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    question_key bigint;
BEGIN
    INSERT INTO questions (test_id, topic_id, question_type_id, text, difficulty,
                           reference_answer, evaluation_criteria)
    VALUES (p_test, p_topic, (SELECT id FROM question_types WHERE question_type = p_type),
            p_text, p_difficulty, p_reference, p_criteria)
    RETURNING id INTO question_key;

    INSERT INTO question_answers (question_id, text, is_correct)
    SELECT question_key, option_text, ordinal = ANY(p_correct)
    FROM unnest(p_options) WITH ORDINALITY AS option_list(option_text, ordinal);
END
$$;

DO $$
DECLARE
    qualification_key bigint;
    direction_key bigint;
    java_chapter bigint;
    backend_chapter bigint;
    diagnostic bigint;
    practice bigint;
    mock_interview bigint;
    final_interview bigint;
    topic1 bigint;
    thematic1 bigint;
    topic2 bigint;
    thematic2 bigint;
    topic3 bigint;
    thematic3 bigint;
    topic4 bigint;
    thematic4 bigint;
BEGIN
    INSERT INTO levels (name, rank) VALUES ('Junior', 1) RETURNING id INTO qualification_key;
    INSERT INTO directions (name, description, level_id)
    VALUES ('Java Backend Junior',
            'Подготовка к собеседованию на позицию младшего Java-разработчика: Java Core, коллекции, HTTP и PostgreSQL.',
            qualification_key) RETURNING id INTO direction_key;
    INSERT INTO chapters (name, direction_id, sort_order)
    VALUES ('Основы Java', direction_key, 1) RETURNING id INTO java_chapter;
    INSERT INTO chapters (name, direction_id, sort_order)
    VALUES ('Веб и базы данных', direction_key, 2) RETURNING id INTO backend_chapter;

    INSERT INTO topics (name, chapter_id, description, sort_order, level_amount)
    VALUES ('Типы и объектная модель Java', java_chapter, 'Ссылочные типы, равенство объектов и полиморфизм.', 1, 10)
    RETURNING id INTO topic1;
    INSERT INTO materials (topic_id, title, content_file)
    VALUES (topic1, 'Типы и равенство объектов', 'demo/java-core.txt');
    INSERT INTO topics (name, chapter_id, description, sort_order, level_amount)
    VALUES ('Коллекции и сложность операций', java_chapter, 'List, Set, Map и подбор структуры данных под задачу.', 2, 10)
    RETURNING id INTO topic2;
    INSERT INTO materials (topic_id, title, content_file)
    VALUES (topic2, 'Как выбрать коллекцию', 'demo/collections.txt');
    INSERT INTO topics (name, chapter_id, description, sort_order, level_amount)
    VALUES ('HTTP и REST API', backend_chapter, 'Методы, коды ответа, идемпотентность и описание ресурсов.', 1, 10)
    RETURNING id INTO topic3;
    INSERT INTO materials (topic_id, title, content_file)
    VALUES (topic3, 'HTTP-контракт веб-сервиса', 'demo/http.txt');
    INSERT INTO topics (name, chapter_id, description, sort_order, level_amount)
    VALUES ('SQL и транзакции', backend_chapter, 'Связи таблиц, соединения, ограничения и атомарные операции.', 2, 10)
    RETURNING id INTO topic4;
    INSERT INTO materials (topic_id, title, content_file)
    VALUES (topic4, 'Ссылочная целостность и транзакции', 'demo/sql.txt');

    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('DIRECTION', direction_key, 'Входная диагностика', 'DIAGNOSTIC') RETURNING id INTO diagnostic;
    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('DIRECTION', direction_key, 'Тренировочный тест Java Backend', 'PRACTICE') RETURNING id INTO practice;
    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('DIRECTION', direction_key, 'Пробное собеседование Java Backend', 'MOCK') RETURNING id INTO mock_interview;
    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('DIRECTION', direction_key, 'Итоговое собеседование Java Backend', 'FINAL') RETURNING id INTO final_interview;
    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('TOPIC', topic1, 'Типы и объектная модель Java · собеседование', 'TOPIC_INTERVIEW')
    RETURNING id INTO thematic1;
    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('TOPIC', topic2, 'Коллекции и сложность операций · собеседование', 'TOPIC_INTERVIEW')
    RETURNING id INTO thematic2;
    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('TOPIC', topic3, 'HTTP и REST API · собеседование', 'TOPIC_INTERVIEW')
    RETURNING id INTO thematic3;
    INSERT INTO tests (target_type, target_id, title, test_type)
    VALUES ('TOPIC', topic4, 'SQL и транзакции · собеседование', 'TOPIC_INTERVIEW')
    RETURNING id INTO thematic4;

    -- Типы и объектная модель Java
    PERFORM pg_temp.add_demo_question(diagnostic, topic1, 'SINGLE',
        'Что сравнивает оператор == у двух переменных типа String?', 1, NULL, NULL,
        ARRAY['Содержимое строк', 'Ссылочную идентичность', 'Длину строк', 'Кодировку'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic1, 'SINGLE',
        'Что верно для двух объектов, равных по equals?', 2, NULL, NULL,
        ARRAY['Это один и тот же объект', 'Их hashCode совпадают', 'Хеш уникален для каждого объекта', 'Их поля обязаны быть public'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic1, 'MULTIPLE',
        'Какие свойства верны для переопределения экземплярного метода?', 3, NULL, NULL,
        ARRAY['Выбор всегда зависит только от типа переменной', 'Выбор реализации зависит от фактического типа объекта', 'Приватный метод родителя можно переопределить', 'Переопределённый метод может расширить доступ'], ARRAY[2, 4]);
    PERFORM pg_temp.add_demo_question(practice, topic1, 'SINGLE',
        'Что вернёт List<String> при вызове get(0) для непустого списка?', 1, NULL, NULL,
        ARRAY['Значение типа Object без приведения', 'Значение типа String', 'Массив String', 'Индекс элемента'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(practice, topic1, 'SINGLE',
        'Как объявить контракт, который могут реализовать несвязанные классы?', 2, NULL, NULL,
        ARRAY['Только через enum', 'Через интерфейс', 'Через экземпляр класса', 'Только статическим полем'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(thematic1, topic1, 'OPEN',
        'Объясните разницу между == и equals на примере двух созданных объектов String.', 1,
        '== сравнивает ссылки, equals сравнивает символы. new String("x") создаёт отдельные объекты, равные по содержанию.',
        'Различить идентичность и равенство, указать результат обеих проверок и привести пример.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic1, topic1, 'OPEN',
        'Почему при переопределении equals обычно нужно переопределять hashCode?', 2,
        'Равные объекты должны иметь одинаковый хеш. Иначе HashMap может искать ключ в другой корзине и не находить равный ключ.',
        'Назвать контракт, объяснить использование хеша при поиске и допустимость коллизий.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic1, topic1, 'OPEN',
        'Спроектируйте два способа уведомления так, чтобы сервис не зависел от конкретного отправителя.', 3,
        'Сервис принимает интерфейс Notifier через конструктор. Реализации EmailNotifier и SmsNotifier реализуют единый метод отправки.',
        'Предложить интерфейс, внедрение зависимости и объяснить заменяемость реализации.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(mock_interview, topic1, 'OPEN',
        'Что случится, если изменить поле ключа, участвующее в equals и hashCode, после добавления в HashMap?', 2,
        'Запись останется в корзине исходного хеша, а поиск по изменённому ключу может обратиться к другой. Ключ лучше сделать неизменяемым.',
        'Объяснить связь хеша и корзины, предложить безопасную модель ключа.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic1, 'OPEN',
        'Чем перегрузка метода отличается от переопределения?', 2,
        'Перегрузка меняет список параметров и разрешается при компиляции. Переопределение даёт реализацию у наследника с совместимой сигнатурой и выбирается в рантайме.',
        'Различить сигнатуры, этап выбора и показать пример обоих механизмов.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic1, 'OPEN',
        'Как представить денежную сумму в Java без ошибок двоичного округления?', 3,
        'Использовать BigDecimal из строки либо целое число минимальных денежных единиц. Правила округления задать явно.',
        'Назвать подход, объяснить ограничение double и описать округление.', NULL, NULL);

    -- Коллекции и сложность операций
    PERFORM pg_temp.add_demo_question(diagnostic, topic2, 'SINGLE',
        'Какая коллекция хранит пары ключ–значение?', 1, NULL, NULL,
        ARRAY['List', 'Map', 'Set', 'Queue'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic2, 'SINGLE',
        'Что обычно происходит при вставке в середину ArrayList?', 2, NULL, NULL,
        ARRAY['Перенастраивается одно звено списка', 'Элементы справа сдвигаются', 'Всегда копируется только вставляемый элемент', 'Массив автоматически сортируется'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic2, 'MULTIPLE',
        'Какие утверждения о коллекциях верны?', 3, NULL, NULL,
        ARRAY['HashMap гарантирует порядок вставки', 'HashSet использует equals и hashCode', 'ArrayList гарантирует уникальность', 'TreeMap упорядочивает ключи'], ARRAY[2, 4]);
    PERFORM pg_temp.add_demo_question(practice, topic2, 'SINGLE',
        'Как сохранить порядок первого появления при дедупликации?', 1, NULL, NULL,
        ARRAY['Использовать HashSet и полагаться на его обход', 'Добавлять элементы в LinkedHashSet', 'Сортировать TreeSet и ожидать исходный порядок', 'Всегда добавлять в ArrayList без проверки'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(practice, topic2, 'SINGLE',
        'Какова сложность доступа по индексу у ArrayList?', 2, NULL, NULL,
        ARRAY['O(log n)', 'O(1)', 'O(n)', 'O(n²)'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(thematic2, topic2, 'OPEN',
        'Как подсчитать частоту слов с помощью Map?', 1,
        'Нормализовать слова по условиям задачи и обновлять Map<String, Integer> через merge. Ключ — слово, значение — число вхождений.',
        'Указать ключ и значение, алгоритм обновления и ожидаемую сложность при хорошем хеше.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic2, topic2, 'OPEN',
        'Как удалить дубликаты из списка с сохранением порядка?', 2,
        'Создать LinkedHashSet из списка. Оставить первое появление каждого элемента и при необходимости преобразовать результат в список.',
        'Подобрать структуру, объяснить порядок и контракт равенства.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic2, topic2, 'OPEN',
        'Когда для поиска по ключу вы выберете TreeMap вместо HashMap?', 3,
        'Когда нужны сортировка, ближайшие ключи или диапазоны. Доступ обычно O(log n), у HashMap ожидается O(1) без упорядочивания.',
        'Сравнить порядок, операции и типичную сложность.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(mock_interview, topic2, 'OPEN',
        'Как выбрать между List, Set и Map для корзины покупок?', 2,
        'Если нужен товар и его количество, подойдёт Map с ID как ключом. List подходит для строк заказа, Set — для набора уникальных ID.',
        'Предложить структуру для оговорённой модели и назвать альтернативы.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic2, 'OPEN',
        'Почему передача обычного HashMap в несколько потоков может быть опасной?', 2,
        'HashMap не потокобезопасен. Для конкурентных обновлений использовать ConcurrentHashMap и атомарные операции, например compute.',
        'Указать гонку обновлений, механизмы синхронизации и атомарную операцию.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic2, 'OPEN',
        'Что учитывают при проектировании equals для объекта, который попадёт в Set?', 3,
        'Нужны рефлексивность, симметричность, транзитивность и согласованность. hashCode должен совпадать у равных объектов; желательно стабильное состояние.',
        'Перечислить свойства контракта, связать их с использованием множества.', NULL, NULL);

    -- HTTP и REST API
    PERFORM pg_temp.add_demo_question(diagnostic, topic3, 'SINGLE',
        'Какой HTTP-метод используют для чтения ресурса?', 1, NULL, NULL,
        ARRAY['POST', 'GET', 'PATCH', 'CONNECT'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic3, 'SINGLE',
        'Какой код уместен при успешном создании ресурса с доступным адресом?', 2, NULL, NULL,
        ARRAY['204 No Content', '201 Created', '301 Moved Permanently', '409 Conflict'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic3, 'MULTIPLE',
        'Что верно для идемпотентного HTTP-метода?', 3, NULL, NULL,
        ARRAY['Повтор обязан вернуть те же заголовки', 'Повтор запроса имеет тот же предполагаемый эффект для состояния', 'Каждый повтор создаёт новую запись', 'Ответы на первый и повторный запросы могут отличаться'], ARRAY[2, 4]);
    PERFORM pg_temp.add_demo_question(practice, topic3, 'SINGLE',
        'Где обычно передают адрес только что созданного ресурса?', 1, NULL, NULL,
        ARRAY['В заголовке Content-Type', 'В заголовке Location', 'В поле метода запроса', 'Только в тексте ошибки'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(practice, topic3, 'SINGLE',
        'Какой код означает, что запрошенный заказ отсутствует?', 2, NULL, NULL,
        ARRAY['201 Created', '404 Not Found', '401 Unauthorized', '500 Internal Server Error'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(thematic3, topic3, 'OPEN',
        'Спроектируйте HTTP API для создания и чтения заказов.', 1,
        'POST /orders создаёт заказ и возвращает 201 + Location. GET /orders/{id} возвращает 200 либо 404. Ошибочные данные дают 400.',
        'Назвать ресурсные маршруты, методы, статусы и поведение при ошибках.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic3, topic3, 'OPEN',
        'Объясните, как избежать дублирования заказа при повторном POST.', 2,
        'Клиент передаёт ключ идемпотентности. Сервер хранит результат для ключа, связывает ключ с аккаунтом и входными данными и проверяет его атомарно.',
        'Описать ключ, хранение результата и обработку одновременных запросов.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic3, topic3, 'OPEN',
        'В чём различие 401 и 403 для защищённого ресурса?', 3,
        '401 сообщает о необходимой или неверной аутентификации. 403 означает отказ в доступе, например когда вошедшему пользователю не хватает прав.',
        'Различить аутентификацию и авторизацию, дать примеры.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(mock_interview, topic3, 'OPEN',
        'Почему приложение с сессионной cookie защищает POST от CSRF?', 2,
        'Браузер может автоматически отправить cookie с запросом, инициированным другим сайтом. Токен, связанный с сессией, подтверждает запрос от формы приложения.',
        'Объяснить автоматическую отправку cookie, назначение токена и область защиты.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic3, 'OPEN',
        'Как возвращать ошибки валидации для формы создания заказа?', 2,
        'Возвращать 400 с машиночитаемыми кодами и привязкой к полям, сообщать понятные ограничения, фиксировать формат контракта.',
        'Указать код, формат ошибок и безопасные сообщения.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic3, 'OPEN',
        'Чем отличаются PUT и PATCH для обновления ресурса?', 3,
        'PUT заменяет представление ресурса и идемпотентен по семантике. PATCH применяет изменения; идемпотентность зависит от содержимого операции.',
        'Сопоставить замену и частичное обновление, обсудить повторные запросы.', NULL, NULL);

    -- SQL и транзакции
    PERFORM pg_temp.add_demo_question(diagnostic, topic4, 'SINGLE',
        'Какое ограничение проверяет существование родительской строки?', 1, NULL, NULL,
        ARRAY['DEFAULT', 'FOREIGN KEY', 'CHECK без обращения к родителю', 'ORDER BY'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic4, 'SINGLE',
        'Какое соединение сохраняет строки левой таблицы без пары справа?', 2, NULL, NULL,
        ARRAY['INNER JOIN', 'LEFT JOIN', 'CROSS JOIN', 'INTERSECT'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(diagnostic, topic4, 'MULTIPLE',
        'Какие утверждения о транзакциях и ограничениях верны?', 3, NULL, NULL,
        ARRAY['COMMIT отменяет запись', 'ROLLBACK отменяет незавершённые изменения транзакции', 'Внешний ключ всегда каскадно удаляет родителя', 'UNIQUE проверяется сервером базы данных'], ARRAY[2, 4]);
    PERFORM pg_temp.add_demo_question(practice, topic4, 'SINGLE',
        'Какой оператор фиксирует успешную транзакцию?', 1, NULL, NULL,
        ARRAY['ROLLBACK', 'COMMIT', 'EXPLAIN', 'VACUUM'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(practice, topic4, 'SINGLE',
        'Чем выбрать группы, в которых больше одного заказа?', 2, NULL, NULL,
        ARRAY['WHERE COUNT(*) > 1 без группировки', 'GROUP BY и HAVING COUNT(*) > 1', 'ORDER BY без условия', 'DISTINCT без условия'], ARRAY[2]);
    PERFORM pg_temp.add_demo_question(thematic4, topic4, 'OPEN',
        'Как найти пользователей без заказов с помощью LEFT JOIN?', 1,
        'Соединить users с orders по orders.user_id = users.id, затем отфильтровать строки по orders.id IS NULL. Альтернатива — NOT EXISTS.',
        'Сохранить строки пользователей, указать ключ соединения и корректную проверку отсутствия.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic4, topic4, 'OPEN',
        'Спроектируйте запись перевода между двумя счетами.', 2,
        'Одна транзакция: проверить достаточность средств и атомарно списать, затем пополнить другой счёт. Блокировки брать в одном порядке или использовать атомарное условное обновление.',
        'Объяснить атомарность, откат, защиту остатка и конкуренцию.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(thematic4, topic4, 'OPEN',
        'Почему проверка уникальности логина только перед INSERT недостаточна?', 3,
        'Два запроса могут одновременно пройти проверку. UNIQUE в БД запрещает дубликат; приложение преобразует ошибку в понятное сообщение.',
        'Описать гонку, ограничение БД и обработку конфликта.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(mock_interview, topic4, 'OPEN',
        'Когда индекс ускоряет запрос, а когда добавляет накладные расходы?', 2,
        'Индекс помогает селективным предикатам, сортировке или соединению. Он занимает место и обновляется при записи; при чтении большой части таблицы план может выбрать сканирование.',
        'Объяснить оба эффекта и предложить проверку через EXPLAIN.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic4, 'OPEN',
        'Чем WHERE отличается от HAVING?', 2,
        'WHERE фильтрует исходные строки до группировки, HAVING — группы после вычисления агрегатов.',
        'Объяснить порядок и привести пример фильтра по COUNT.', NULL, NULL);
    PERFORM pg_temp.add_demo_question(final_interview, topic4, 'OPEN',
        'Как оставить историю, когда типовой вопрос снимают с публикации?', 3,
        'Сохранить запись с её идентификатором, пометить архивной и исключить из нового выбора. История попытки использует снимок вопроса и выбранные варианты.',
        'Различить архивирование, ссылочную целостность и снимок.', NULL, NULL);
END
$$;

DROP FUNCTION pg_temp.add_demo_question(bigint, bigint, text, text, integer, text, text, text[], integer[]);
